package com.salesdrone.app.ui;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class LeadFieldsTest {
    @Test public void workspaceLabelsVisibilityAndOrderApplyToHistoricalRecords() throws Exception {
        JSONObject config = new JSONObject().put("labels", new JSONObject().put("phone", "Mobile"))
                .put("hiddenFields", new JSONArray().put("email")).put("fieldOrder", new JSONArray().put("zone"));
        assertEquals("Mobile", LeadFields.label(config, "phone"));
        assertFalse(LeadFields.visible(config, "email"));
        assertTrue(LeadFields.visible(config, "phone"));
        assertFalse(LeadFields.visible(null, "phone"));
        assertEquals(Arrays.asList("zone", "phone", "email"), LeadFields.ordered(config, Arrays.asList("phone", "email", "zone")));
    }

    @Test public void customValuesKeepFalseZeroAndListsDistinctFromMissingValues() throws Exception {
        JSONObject lead = new JSONObject().put("customFields", new JSONObject().put("cf_count", 0)
                .put("cf_flag", false).put("cf_clear", JSONObject.NULL)
                .put("cf_contact", new JSONArray().put("Phone").put("Email")));
        assertEquals("0", LeadFields.value(lead, "cf_count"));
        assertEquals("No", LeadFields.value(lead, "cf_flag"));
        assertEquals("", LeadFields.value(lead, "cf_clear"));
        assertEquals("", LeadFields.value(lead, "cf_unset"));
        assertEquals("Phone, Email", LeadFields.value(lead, "cf_contact"));
    }
}
