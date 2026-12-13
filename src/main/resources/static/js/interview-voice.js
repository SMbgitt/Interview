(() => {
    const question = document.querySelector("[data-speech-question]");
    if (!question) return;
    const status = document.querySelector("[data-voice-status]");
    const synth = window.speechSynthesis;
    const setting = "interview.voice.enabled";
    if (synth && window.SpeechSynthesisUtterance) {
        const enabled = document.querySelector("[data-voice-enabled]");
        const play = document.querySelector("[data-voice-play]");
        const stop = document.querySelector("[data-voice-stop]");
        document.querySelector("[data-voice-playback]").hidden = false;
        const speak = () => {
            if (!enabled.checked) return;
            synth.cancel();
            const utterance = new SpeechSynthesisUtterance(question.textContent.trim());
            utterance.lang = "ru-RU";
            utterance.voice = synth.getVoices().find(voice => /^ru(?:-|$)/i.test(voice.lang)) ?? null;
            utterance.onerror = event => {
                if (!["canceled", "interrupted"].includes(event.error))
                    status.textContent = "Озвучивание недоступно. Можно продолжить в текстовом режиме.";
            };
            synth.speak(utterance);
        };
        try { enabled.checked = localStorage.getItem(setting) === "true"; } catch {}
        play.disabled = stop.disabled = !enabled.checked;
        enabled.addEventListener("change", () => {
            try { localStorage.setItem(setting, String(enabled.checked)); } catch {}
            play.disabled = stop.disabled = !enabled.checked;
            if (enabled.checked) speak();
            else synth.cancel();
        });
        play.addEventListener("click", speak);
        stop.addEventListener("click", () => synth.cancel());
        window.addEventListener("pagehide", () => synth.cancel());
        if (enabled.checked) speak();
    }

    const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    const answer = document.querySelector("#open-answer, #clarification-answer");
    if (!Recognition || !answer) return;
    const dictate = document.querySelector("[data-voice-dictate]");
    document.querySelector("[data-voice-input]").hidden = false;
    const recognition = new Recognition();
    recognition.lang = "ru-RU";
    let listening = false;
    recognition.onend = () => {
        listening = false;
        dictate.textContent = "Начать диктовку";
    };
    recognition.onerror = () => {
        status.textContent = "Диктовка недоступна. Можно ввести ответ вручную.";
    };
    recognition.onresult = event => {
        const text = event.results[event.resultIndex][0].transcript.trim();
        answer.value = [answer.value.trimEnd(), text].filter(Boolean).join(" ").slice(0, answer.maxLength);
        status.textContent = "Текст добавлен. Проверьте его перед отправкой.";
    };
    dictate.addEventListener("click", () => {
        if (listening) {
            recognition.stop();
            return;
        }
        try {
            synth?.cancel();
            recognition.start();
            listening = true;
            dictate.textContent = "Остановить диктовку";
        } catch {
            recognition.onerror();
        }
    });
})();
