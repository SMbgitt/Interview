package ru.interview.trainer.ai;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("!'${interview.ai.mode}'.equalsIgnoreCase('MOCK')")
class ModelInterviewer implements InterviewProvider {
    private final ChatCompletionClient client;
    private final AiSettings settings;
    private final String prompt = AiPrompts.load(AiPrompts.INTERVIEWER);

    ModelInterviewer(ChatCompletionClient client, AiSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override public AiReply<String> clarify(Input input) {
        var options = settings.activeInterviewerModel().startsWith("deepseek/")
                ? Map.<String, Object>of("temperature", 0.7) : Map.<String, Object>of();
        String instructions = settings.mode() == AiSettings.Mode.DEEPSEEK
                ? prompt + "\nПример формата JSON: {\"question\":null}" : prompt;
        var reply = client.complete(settings.activeInterviewerModel(), AiPrompts.INTERVIEWER, instructions, input,
                settings.interviewerStructuredOutputs() ? AiOutput.CLARIFICATION : null, options);
        return new AiReply<>(AiOutput.clarification(reply), reply.model(), reply.promptVersion(), reply.usage());
    }
}
