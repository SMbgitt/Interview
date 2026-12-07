(() => {
    const charts = Array.from(document.querySelectorAll("[data-chart]"), root => {
        const points = Array.from(root.querySelectorAll("[data-time]"), row => ({
            time: Date.parse(row.dataset.time),
            value: Number(row.querySelector("[data-point]").textContent),
            demo: row.dataset.source === "demo"
        })).filter(point => Number.isFinite(point.time) && Number.isFinite(point.value))
            .sort((a, b) => a.time - b.time);
        if (!points.length) return null;
        const canvas = document.createElement("canvas");
        canvas.setAttribute("aria-hidden", "true");
        root.prepend(canvas);
        const context = canvas.getContext("2d");
        if (!context) return null;
        function draw() {
            const width = canvas.clientWidth;
            const height = canvas.clientHeight;
            if (width < 100 || height < 60) return;
            const ratio = window.devicePixelRatio || 1;
            canvas.width = width * ratio;
            canvas.height = height * ratio;
            context.scale(ratio, ratio);
            const left = 40, right = width - 18, top = 36, bottom = height - 33;
            const max = Number(root.dataset.max);
            const first = points[0].time, last = points.at(-1).time;
            const x = time => first === last ? (left + right) / 2 : left + (time - first) / (last - first) * (right - left);
            const y = value => bottom - value / max * (bottom - top);
            const color = getComputedStyle(root).color;
            context.font = "12px system-ui, sans-serif";
            context.strokeStyle = context.fillStyle = color;
            context.fillText(root.dataset.chart, left, 16, right - left);
            for (const tick of [0, max / 2, max]) {
                context.fillText(String(tick), 4, y(tick) + 4, left - 8);
                context.globalAlpha = .25;
                context.beginPath();
                context.moveTo(left, y(tick));
                context.lineTo(right, y(tick));
                context.stroke();
                context.globalAlpha = 1;
            }
            const dates = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "short" });
            context.fillText(dates.format(first), left, height - 9);
            if (first !== last) {
                const end = dates.format(last);
                context.fillText(end, right - context.measureText(end).width, height - 9);
            }
            for (const demo of [false, true]) {
                const series = points.filter(point => point.demo === demo);
                context.setLineDash(demo ? [4, 4] : []);
                context.beginPath();
                series.forEach((point, index) => {
                    if (index === 0) context.moveTo(x(point.time), y(point.value));
                    else context.lineTo(x(point.time), y(point.value));
                });
                context.stroke();
                context.setLineDash([]);
                for (const point of series) {
                    context.beginPath();
                    context.arc(x(point.time), y(point.value), 4, 0, Math.PI * 2);
                    if (demo) context.stroke();
                    else context.fill();
                }
            }
        }
        new ResizeObserver(draw).observe(canvas);
        draw();
        return draw;
    }).filter(Boolean);
    new MutationObserver(() => charts.forEach(draw => draw())).observe(document.documentElement,
        { attributes: true, attributeFilter: ["data-catalog-theme"] });
})();
