package com.voiceguard;

import com.voiceguard.batch.BatchLimits;
import com.voiceguard.evaluation.HybridEvaluation;
import com.voiceguard.evaluation.StandaloneEvaluation;
import com.voiceguard.semantic.SemanticAnalysisProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.util.Arrays;

@SpringBootApplication
@EnableConfigurationProperties({BatchLimits.class, SemanticAnalysisProperties.class})
public class VoiceGuardApplication {
    public static void main(String[] args) {
        var arguments = Arrays.asList(args);
        boolean standard = arguments.contains("--voiceguard.evaluate=true");
        boolean hybrid = arguments.contains("--voiceguard.hybrid-evaluate=true");
        if (!standard && !hybrid) {
            SpringApplication.run(VoiceGuardApplication.class, args);
            return;
        }
        if (standard && hybrid) {
            System.err.println("Choose one evaluation mode per invocation.");
            System.exit(1);
        }
        var application = new SpringApplication(VoiceGuardApplication.class);
        application.setAdditionalProfiles("standalone");
        application.setWebApplicationType(WebApplicationType.NONE);
        try (var context = application.run(args)) {
            int exit = hybrid ? context.getBean(HybridEvaluation.class).run()
                    : context.getBean(StandaloneEvaluation.class).run();
            if (exit == 0) {
                return;
            }
        } catch (Exception exception) {
            System.err.println("Evaluation failed (" + exception.getClass().getSimpleName() + ").");
        }
        System.exit(1);
    }
}
