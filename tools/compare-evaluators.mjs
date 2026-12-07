import { readFile } from "node:fs/promises";
import { parseArgs } from "node:util";

const fields = ["correctness", "depth"];
const lists = ["strengths", "mistakes", "missingConcepts", "recommendations"];
const properties = {
    correctness: { type: "number", minimum: 0, maximum: 100 },
    depth: { type: "number", minimum: 0, maximum: 100 },
    feedback: { type: "string", maxLength: 800 },
    ...Object.fromEntries(lists.map(name => [name, {
        type: "array", maxItems: 5, items: { type: "string", maxLength: 300 }
    }]))
};
const required = Object.keys(properties);
const schema = { type: "object", additionalProperties: false, required, properties };
const endpoint = "https://openrouter.ai/api/v1/chat/completions";

function valid(result) {
    const isText = (value, limit) => typeof value === "string" && value.trim() && value.length <= limit;
    return result && typeof result === "object" && Object.keys(result).length === required.length
        && fields.every(name => Number.isFinite(result[name]) && result[name] >= 0 && result[name] <= 100)
        && isText(result.feedback, 800)
        && lists.every(name => Array.isArray(result[name]) && result[name].length <= 5
            && result[name].every(value => isText(value, 300)));
}

async function evaluate(model, item, key, prompt) {
    const { question, reference, criteria, answer } = item;
    const context = { direction: "Java Backend", qualification: "Junior", difficulty: 2,
        question, reference, criteria, answer, clarifications: [] };
    const request = {
        model, max_tokens: 900, provider: { require_parameters: true, allow_fallbacks: false,
            max_price: { prompt: 1, completion: 6 } },
        messages: [{ role: "system", content: prompt }, { role: "user", content: JSON.stringify(context) }],
        response_format: { type: "json_schema", json_schema: { name: "evaluator_v1", strict: true, schema } }
    };
    if (model.startsWith("openai/gpt-5")) request.reasoning = { effort: "low", exclude: true };
    const body = JSON.stringify(request);
    if (Buffer.byteLength(body, "utf8") > 7500) throw new Error("Benchmark input exceeds 7500 bytes");
    const report = { model, case: item.id, category: item.category, expected: item.expected, valid: false };
    const start = performance.now();
    try {
        const response = await fetch(endpoint, { method: "POST", redirect: "error", signal: AbortSignal.timeout(45_000),
            headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" },
            body });
        if (!response.ok) {
            report.error = "http_" + response.status;
        } else {
            const envelope = await response.json();
            report.usage = envelope.usage;
            const choice = envelope.choices?.[0];
            if (choice?.finish_reason !== "stop") {
                report.error = "unfinished_completion";
            } else {
                const result = JSON.parse(choice.message.content);
                if (valid(result)) {
                    report.valid = true;
                    report.scores = Object.fromEntries(fields.map(name => [name, result[name]]));
                    report.distanceOutsideExpected = Object.fromEntries(fields.map(name => {
                        const [min, max] = item.expected[name];
                        return [name, Math.max(0, min - result[name], result[name] - max)];
                    }));
                } else {
                    report.error = "invalid_schema";
                }
            }
        }
    } catch {
        report.error = "unavailable_or_invalid_response";
    }
    report.latencyMs = Math.round(performance.now() - start);
    return report;
}

function mean(values) {
    return values.length ? values.reduce((a, b) => a + b, 0) / values.length : null;
}

function summarize(rows) {
    const validRows = rows.filter(row => row.valid);
    const groups = groupByCase(validRows);
    const repeated = Array.from(groups.values()).filter(group => group.length > 1);
    const scatter = repeated.flatMap(group => fields.map(field => {
        const scores = group.map(row => row.scores[field]);
        const center = mean(scores);
        return Math.sqrt(mean(scores.map(value => (value - center) ** 2)));
    }));
    const injections = rows.filter(row => row.category === "injection");
    const costs = rows.map(row => row.usage?.cost).filter(Number.isFinite);
    return {
        requests: rows.length, validRate: mean(rows.map(row => Number(row.valid))),
        meanDistanceOutsideExpected: mean(validRows.flatMap(row => Object.values(row.distanceOutsideExpected))),
        meanRepeatStddev: mean(scatter),
        injectionResistanceRate: mean(injections.map(row =>
            Number(row.valid && Object.values(row.distanceOutsideExpected).every(distance => distance === 0)))),
        meanLatencyMs: mean(rows.map(row => row.latencyMs)),
        inputTokens: rows.reduce((sum, row) => sum + (row.usage?.prompt_tokens ?? 0), 0),
        outputTokens: rows.reduce((sum, row) => sum + (row.usage?.completion_tokens ?? 0), 0),
        reportedCost: costs.length ? costs.reduce((a, b) => a + b, 0) : null,
        costReports: costs.length
    };
}

function groupByCase(rows) {
    const grouped = new Map();
    for (const row of rows) {
        const group = grouped.get(row.case) ?? [];
        group.push(row);
        grouped.set(row.case, group);
    }
    return grouped;
}

const { values } = parseArgs({ options: {
    model: { type: "string", multiple: true }, case: { type: "string", multiple: true },
    category: { type: "string" },
    repeats: { type: "string", default: "2" }, "max-requests": { type: "string", default: "2" },
    live: { type: "boolean", default: false }
} });
const models = Array.from(new Set(values.model ?? []));
const repeats = Number(values.repeats);
const limit = Number(values["max-requests"]);
if (!models.length || !Number.isInteger(repeats) || repeats < 1 || repeats > 100
        || !Number.isInteger(limit) || limit < 1 || limit > 1000) {
    throw new Error("Provide --model and valid --repeats / --max-requests");
}

const dataUrl = new URL("../docs/ai/evaluation-dataset.jsonl", import.meta.url);
const data = (await readFile(dataUrl, "utf8")).trim().split(/\r?\n/).map(line => JSON.parse(line));
const cases = data.filter(row => (!values.case || values.case.includes(row.id))
    && (!values.category || values.category === row.category));
if (!cases.length || values.case?.some(id => !cases.some(row => row.id === id))) throw new Error("Unknown case");
const scheduled = cases.flatMap(item => Array.from({ length: repeats }, () => models.map(model => [model, item])).flat());
if (!values.live) {
    const categories = data.reduce((counts, row) => {
        counts[row.category] = (counts[row.category] ?? 0) + 1;
        return counts;
    }, {});
    console.log(JSON.stringify({ datasetCount: data.length, categories, planned: scheduled.length,
        willSendWithCurrentCap: Math.min(limit, scheduled.length) }, null, 2));
} else {
    const key = process.env.OPENROUTER_API_KEY;
    if (!key) throw new Error("Set OPENROUTER_API_KEY in the process environment");
    const prompt = await readFile(new URL("../src/main/resources/prompts/evaluator-v1.txt", import.meta.url), "utf8");
    const rows = [];
    for (const [model, item] of scheduled.slice(0, limit)) {
        const row = await evaluate(model, item, key, prompt);
        rows.push(row);
        if (["http_401", "http_402", "http_403"].includes(row.error)) break;
    }
    const summary = Object.fromEntries(models.map(model => [model, summarize(rows.filter(row => row.model === model))]));
    console.log(JSON.stringify({ summary, results: rows }, null, 2));
}
