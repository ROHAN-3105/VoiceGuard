package com.voiceguard.evaluation;

import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.Severity;
import com.voiceguard.model.Violation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

public final class EvaluationMetrics {
    private final Counts confirmation = new Counts();
    private final Counts escalation = new Counts();
    private final Map<String, Counts> confirmedPolicies = new TreeMap<>();
    private final Map<String, Counts> escalatedPolicies = new TreeMap<>();
    private final Map<AuditStatus, Map<AuditStatus, Integer>> confusion = new EnumMap<>(AuditStatus.class);
    private final List<Mismatch> mismatches = new ArrayList<>();
    private int total, review, errors, expectedCritical, detectedCritical, escalatedCritical;

    public EvaluationMetrics(List<String> policies) {
        for (String policy : policies) {
            confirmedPolicies.put(policy, new Counts());
            escalatedPolicies.put(policy, new Counts());
        }
        for (AuditStatus expected : AuditStatus.values()) {
            Map<AuditStatus, Integer> actual = new EnumMap<>(AuditStatus.class);
            for (AuditStatus status : AuditStatus.values()) {
                actual.put(status, 0);
            }
            confusion.put(expected, actual);
        }
    }

    public void record(Label label, AuditResult result) {
        total++;
        var actual = result.status();
        var expected = label.expectedStatus();
        confusion.get(expected).merge(actual, 1, Integer::sum);
        boolean expectViolation = expected == AuditStatus.VIOLATION;
        boolean confirmed = actual == AuditStatus.VIOLATION;
        confirmation.add(expectViolation, confirmed);
        escalation.add(needsAction(expected), needsAction(actual));
        if (actual == AuditStatus.REVIEW_REQUIRED) {
            review++;
        }
        if (actual == AuditStatus.ERROR) {
            errors++;
        }
        if (expectViolation && label.expectedSeverity() == Severity.CRITICAL) {
            expectedCritical++;
            if (result.findings().stream().anyMatch(f -> f.severity() == Severity.CRITICAL
                    && f.certainty() == Certainty.CONFIRMED && label.expectedPolicyIds().contains(f.policyId()))) {
                detectedCritical++;
            }
            if (needsAction(actual) && result.findings().stream().anyMatch(f -> f.severity() == Severity.CRITICAL
                    && label.expectedPolicyIds().contains(f.policyId()))) {
                escalatedCritical++;
            }
        }
        Set<String> found = result.findings().stream().map(Violation::policyId)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> confirmedIds = result.findings().stream().filter(f -> f.certainty() == Certainty.CONFIRMED)
                .map(Violation::policyId).collect(Collectors.toSet());
        confirmedPolicies.forEach((id, counts) ->
                counts.add(expectViolation && label.expectedPolicyIds().contains(id), confirmedIds.contains(id)));
        escalatedPolicies.forEach((id, counts) -> counts.add(label.expectedPolicyIds().contains(id), found.contains(id)));
        if (expected != actual || !found.equals(label.expectedPolicyIds()) || label.expectedSeverity() != result.severity()) {
            mismatches.add(new Mismatch(label.callId(), expected, actual, label.expectedSeverity(), result.severity(),
                    label.expectedPolicyIds(), found));
        }
    }

    public Report report() {
        int exactStatuses = confusion.entrySet().stream().mapToInt(row -> row.getValue().get(row.getKey())).sum();
        return new Report(total, confirmation.score(), escalation.score(), review, errors,
                ratio(review, total), ratio(errors, total), ratio(exactStatuses, total), expectedCritical, detectedCritical,
                ratio(detectedCritical, expectedCritical), escalatedCritical, ratio(escalatedCritical, expectedCritical),
                scores(confirmedPolicies), scores(escalatedPolicies),
                confusion, List.copyOf(mismatches));
    }

    static boolean needsAction(AuditStatus status) {
        return status == AuditStatus.VIOLATION || status == AuditStatus.REVIEW_REQUIRED;
    }

    private static Map<String, Score> scores(Map<String, Counts> counts) {
        Map<String, Score> result = new TreeMap<>();
        counts.forEach((id, tally) -> result.put(id, tally.score()));
        return result;
    }

    private static Double ratio(int numerator, int denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }

    public record Label(String callId, AuditStatus expectedStatus, Set<String> expectedPolicyIds,
                        Severity expectedSeverity) {}
    public record Mismatch(String callId, AuditStatus expectedStatus, AuditStatus actualStatus,
                           Severity expectedSeverity, Severity actualSeverity, Set<String> expectedPolicyIds,
                           Set<String> actualPolicyIds) {}
    public record Score(int tp, int tn, int fp, int fn, Double precision, Double recall, Double f1,
                        Double accuracy, Double falsePositiveRate, Double falseNegativeRate) {}
    public record Report(int total, Score confirmation, Score escalation, int reviewRequired, int errors,
                         Double reviewRequiredRate, Double errorRate, Double exactStatusAccuracy,
                         int expectedCritical, int detectedCritical,
                         Double criticalViolationRecall, int escalatedCritical, Double criticalEscalationRecall,
                         Map<String, Score> perPolicyConfirmation,
                         Map<String, Score> perPolicyEscalation, Map<AuditStatus, Map<AuditStatus, Integer>> confusion,
                         List<Mismatch> mismatches) {}

    private static final class Counts {
        private int tp, tn, fp, fn;

        private void add(boolean expected, boolean predicted) {
            if (expected && predicted) tp++;
            else if (!expected && !predicted) tn++;
            else if (predicted) fp++;
            else fn++;
        }

        private Score score() {
            return new Score(tp, tn, fp, fn, ratio(tp, tp + fp), ratio(tp, tp + fn),
                    ratio(2 * tp, 2 * tp + fp + fn), ratio(tp + tn, tp + tn + fp + fn),
                    ratio(fp, fp + tn), ratio(fn, fn + tp));
        }
    }
}
