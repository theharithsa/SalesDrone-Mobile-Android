package com.salesdrone.app.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Presentation rules shared by the lead profile and editor. Values remain in their API types. */
final class LeadFields {
    private LeadFields() {}

    static final List<String> CONTACT = Arrays.asList("phone", "email", "company", "jobTitle", "website", "location", "zone", "countryCode");
    static final List<String> ENQUIRY = Arrays.asList("stage", "source", "enquiryDate", "legacyStatus", "assignedToUid",
            "tags", "latestComment", "initialDiscussion", "comments", "followUp1", "followUp2", "followUp3", "followUp4",
            "lastCallOutcome", "lastContactAt", "createdAt", "updatedAt", "serial", "originalPhone", "originalEnquiryDate");

    static String label(JSONObject config, String key) {
        JSONObject labels = config == null ? null : config.optJSONObject("labels");
        if (labels != null && !labels.isNull(key) && !labels.optString(key).isEmpty()) return labels.optString(key);
        for (JSONObject field : custom(config)) if (key.equals(field.optString("id"))) return field.optString("label");
        return switch (key) {
            case "name" -> "Name"; case "phone" -> "Phone"; case "email" -> "Email"; case "company" -> "Company";
            case "stage" -> "Sales stage"; case "source" -> "Enquiry source"; case "jobTitle" -> "Job title";
            case "zone" -> "Sector"; case "location" -> "City / location"; case "enquiryDate" -> "Enquiry date";
            case "legacyStatus" -> "Enquiry status"; case "assignedToUid" -> "Assigned to"; case "website" -> "Website";
            case "countryCode" -> "Country code"; case "serial" -> "Import serial"; case "tags" -> "Tags";
            case "latestComment" -> "Latest comment"; case "comments" -> "Other initial comment";
            case "initialDiscussion" -> "Initial discussion"; case "originalPhone" -> "Original phone";
            case "originalEnquiryDate" -> "Original enquiry date"; case "lastCallOutcome" -> "Last call outcome";
            case "lastContactAt" -> "Last contacted"; case "createdAt" -> "Created"; case "updatedAt" -> "Updated";
            case "followUp1","followUp2","followUp3","followUp4" -> "Follow-up " + key.charAt(key.length() - 1);
            default -> key;
        };
    }

    static List<String> strings(JSONArray array) {
        List<String> out = new ArrayList<>();
        if (array != null) for (int i = 0; i < array.length(); i++) if (!array.isNull(i)) out.add(array.optString(i));
        return out;
    }

    static List<JSONObject> custom(JSONObject config) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray fields = config == null ? null : config.optJSONArray("customFields");
        if (fields != null) for (int i = 0; i < fields.length(); i++) {
            JSONObject field = fields.optJSONObject(i);
            if (field != null && !field.optString("id").isEmpty()) out.add(field);
        }
        return out;
    }

    static List<String> ordered(JSONObject config, List<String> keys) {
        List<String> result = new ArrayList<>(keys);
        List<String> order = strings(config == null ? null : config.optJSONArray("fieldOrder"));
        result.sort(Comparator.comparingInt(k -> order.contains(k) ? order.indexOf(k) : Integer.MAX_VALUE));
        return result;
    }

    static boolean visible(JSONObject config, String key) {
        return config != null && !strings(config.optJSONArray("hiddenFields")).contains(key);
    }

    static String value(JSONObject lead, String key) {
        JSONObject source = key.startsWith("cf_") && lead != null ? lead.optJSONObject("customFields") : lead;
        Object value = source == null ? null : source.opt(key);
        if (value == null || value == JSONObject.NULL) return "";
        if (value instanceof JSONArray array) return String.join(", ", strings(array));
        if (value instanceof Boolean checked) return checked ? "Yes" : "No";
        return value.toString();
    }
}
