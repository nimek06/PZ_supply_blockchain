package pl.pz.supplyblockchain.application;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import pl.pz.supplyblockchain.domain.TelemetryReport;
import tools.jackson.databind.ObjectMapper;

@Component
public class ProfileValidator {

    private final Map<String, StageProfile> profiles;

    public ProfileValidator(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("profiles/ebike-v1.json").getInputStream()) {
            ProfileDocument document = objectMapper.readValue(input, ProfileDocument.class);
            this.profiles = document.profiles();
        } catch (IOException exception) {
            throw new IllegalStateException("unable to load measurement profile", exception);
        }
    }

    public void validate(TelemetryReport report) {
        String stageKey = Integer.toString(report.stageId());
        StageProfile profile = profiles.get(stageKey);
        if (profile == null) {
            throw new DomainException(ErrorCode.PROFILE_VIOLATION, "no measurement profile for stage");
        }
        Map<String, Object> measurements = report.measurements();
        if (measurements == null || measurements.isEmpty()) {
            throw new DomainException(ErrorCode.PROFILE_VIOLATION, "measurements are required by the profile");
        }
        Map<String, FieldRule> required = profile.fields() == null ? Map.of() : profile.fields();
        Map<String, FieldRule> optional = profile.optionalFields() == null ? Map.of() : profile.optionalFields();

        for (String key : measurements.keySet()) {
            if (!required.containsKey(key) && !optional.containsKey(key)) {
                throw new DomainException(
                        ErrorCode.PROFILE_VIOLATION, "measurement " + key + " is not part of the profile");
            }
        }
        for (String key : required.keySet()) {
            if (!measurements.containsKey(key)) {
                throw new DomainException(
                        ErrorCode.PROFILE_VIOLATION, "measurement " + key + " is required by the profile");
            }
        }
        for (Map.Entry<String, Object> entry : measurements.entrySet()) {
            FieldRule rule = required.containsKey(entry.getKey())
                    ? required.get(entry.getKey())
                    : optional.get(entry.getKey());
            validateValue(entry.getKey(), entry.getValue(), rule);
        }

        if (profile.qaRule() == null || "NONE".equals(profile.qaRule())) {
            return;
        }
        Map<String, Long> integerValues = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : measurements.entrySet()) {
            integerValues.put(entry.getKey(), ((Number) entry.getValue()).longValue());
        }
        boolean measurementsPass = evaluate(profile.qaRule(), integerValues);
        if (report.qaPassed() != measurementsPass) {
            throw new DomainException(ErrorCode.PROFILE_VIOLATION,
                    "qaPassed is inconsistent with the measurement profile");
        }
    }

    private static void validateValue(String key, Object value, FieldRule rule) {
        String type = rule.type() == null ? "integer" : rule.type();
        switch (type) {
            case "integer" -> {
                if (!(value instanceof Long) && !(value instanceof Integer)) {
                    throw new DomainException(
                            ErrorCode.PROFILE_VIOLATION, "measurement " + key + " must be an integer");
                }
                long number = ((Number) value).longValue();
                if ((rule.min() != null && number < rule.min())
                        || (rule.max() != null && number > rule.max())) {
                    throw new DomainException(
                            ErrorCode.PROFILE_VIOLATION,
                            "measurement " + key + " is outside the profile range");
                }
            }
            case "number" -> {
                if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                    throw new DomainException(
                            ErrorCode.PROFILE_VIOLATION, "measurement " + key + " must be a number");
                }
            }
            case "string" -> {
                if (!(value instanceof String)) {
                    throw new DomainException(
                            ErrorCode.PROFILE_VIOLATION, "measurement " + key + " must be a string");
                }
            }
            case "boolean" -> {
                if (!(value instanceof Boolean)) {
                    throw new DomainException(
                            ErrorCode.PROFILE_VIOLATION, "measurement " + key + " must be a boolean");
                }
            }
            default -> throw new DomainException(
                    ErrorCode.PROFILE_VIOLATION, "unknown profile field type " + type);
        }
        List<String> allowedValues = rule.allowedValues();
        if (allowedValues != null && !allowedValues.isEmpty()) {
            if (!(value instanceof String string) || !allowedValues.contains(string)) {
                throw new DomainException(
                        ErrorCode.PROFILE_VIOLATION, "measurement " + key + " is not an allowed value");
            }
        }
    }

    private static boolean evaluate(String rule, Map<String, Long> measurements) {
        return switch (rule) {
            case "CHECKLIST_COMPLETE" ->
                    measurements.get("checklistItemsPassed").equals(measurements.get("checklistItemsTotal"));
            case "OPERATIONS_COMPLETE" ->
                    measurements.get("operationsCompleted").equals(measurements.get("operationsTotal"));
            case "QUALITY_CONTROL" ->
                    measurements.get("defectsFound") == 0L
                            && measurements.get("checklistItemsPassed")
                                    .equals(measurements.get("checklistItemsTotal"));
            case "LABELS_COMPLETE" ->
                    measurements.get("labelsApplied").equals(measurements.get("unitsPacked"));
            default -> throw new DomainException(
                    ErrorCode.PROFILE_VIOLATION, "unknown profile rule " + rule);
        };
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    private record ProfileDocument(Map<String, StageProfile> profiles) {
    }

    private record StageProfile(
            Map<String, FieldRule> fields,
            Map<String, FieldRule> optionalFields,
            String qaRule) {
    }

    private record FieldRule(Long min, Long max, String type, List<String> allowedValues) {
    }
}
