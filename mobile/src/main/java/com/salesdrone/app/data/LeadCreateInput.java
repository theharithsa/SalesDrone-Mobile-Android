package com.salesdrone.app.data;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.json.JSONException;
import org.json.JSONObject;

/** The manual enquiry sent by a signed-in rep. The server assigns the owner and initial stage. */
public final class LeadCreateInput {
    private LeadCreateInput() {}

    public static JSONObject build(String name, String company, String phone, LocalDate enquiryDate,
                                   JSONObject customFields) throws ApiError {
        JSONObject body = new JSONObject();
        try {
            body.put("name", name.trim());
            body.put("company", company.trim());
            body.put("phone", phone.trim());
            body.put("enquiryDate", enquiryDate.toString());
            if (customFields.length() > 0) body.put("customFields", customFields);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        validate(body);
        return body;
    }

    public static boolean validPhone(String phone) {
        int digits = phone.replaceAll("[^0-9]", "").length();
        return digits >= 7 && digits <= 15 && phone.matches("\\+?[0-9\\s().-]+");
    }

    public static void validate(JSONObject body) throws ApiError {
        if (body.optString("name").trim().isEmpty())
            throw new ApiError(400, "NAME_REQUIRED", "Enter the lead’s name.");
        String phone = body.optString("phone").trim();
        if (phone.isEmpty()) throw new ApiError(400, "PHONE_REQUIRED", "Enter a phone number.");
        if (phone.length() > 40 || !validPhone(phone)) throw new ApiError(400, "PHONE", "Enter a phone number with 7 to 15 digits.");
        String date = body.optString("enquiryDate");
        try {
            if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new DateTimeParseException("", date, 0);
            LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw new ApiError(400, "REQUIRED", "Choose a valid enquiry date.");
        }
    }
}
