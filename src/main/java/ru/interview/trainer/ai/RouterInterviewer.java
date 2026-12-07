package ru.interview.trainer.ai;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "interview.ai.mode", havingValue = "OPENROUTER")
class RouterInterviewer implements InterviewProvider {
    private final OpenRouterClient client;
    private final AiSettings settings;
    private final String prompt = AiPrompts.load(AiPrompts.INTERVIEWER);

    RouterInterviewer(OpenRouterClient client, AiSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override public AiReply<String> clarify(Input input) {
        var options = settings.interviewerModel().startsWith("deepseek/")
                ? Map.<String, Object>of("temperature", 0.7) : Map.<String, Object>of();
        var reply = client.complete(settings.interviewerModel(), AiPrompts.INTERVIEWER, prompt, input,
                settings.interviewerStructuredOutputs() ? AiOutput.CLARIFICATION : null, options);
        return new AiReply<>(AiOutput.clarification(reply), reply.model(), reply.promptVersion(), reply.usage());
    }
}
