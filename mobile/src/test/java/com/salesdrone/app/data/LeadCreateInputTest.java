package com.salesdrone.app.data;

import static org.junit.Assert.*;

import java.time.LocalDate;
import org.json.JSONObject;
import org.junit.Test;

public class LeadCreateInputTest {
    @Test public void acceptsFormattedNumbersAndBothDigitLimits() {
        for (String phone : new String[]{"1234567", "+123456789012345", "+1 (202) 555-0189"}) {
            assertTrue(phone, LeadCreateInput.validPhone(phone));
        }
    }

    @Test public void rejectsOutOfRangeAndMalformedNumbers() {
        for (String phone : new String[]{"123456", "+1234567890123456", "1234567x", "12+34567"}) {
            assertFalse(phone, LeadCreateInput.validPhone(phone));
        }
    }

    @Test public void trimsFieldsAndOmitsServerOwnedValues() throws Exception {
        JSONObject body = LeadCreateInput.build(" Pat ", " Example ", " 1234567 ",
                LocalDate.of(2028, 2, 29), new JSONObject());
        assertEquals("Pat", body.getString("name"));
        assertEquals("Example", body.getString("company"));
        assertEquals("1234567", body.getString("phone"));
        assertEquals("2028-02-29", body.getString("enquiryDate"));
        assertEquals(4, body.length());
    }

    @Test public void rejectsImpossibleDatesAndMissingPhoneWithDistinctErrors() throws Exception {
        JSONObject body = new JSONObject().put("phone", "1234567").put("enquiryDate", "2027-02-29");
        assertEquals("REQUIRED", assertThrows(ApiError.class, () -> LeadCreateInput.validate(body)).code);
        body.put("phone", "  ");
        assertEquals("PHONE_REQUIRED", assertThrows(ApiError.class, () -> LeadCreateInput.validate(body)).code);
    }
}
