package com.salesdrone.app.data;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class WorkspaceToolTest {
    private static JSONObject profile(String role, String... caps) throws Exception {
        return new JSONObject()
                .put(
                        "member",
                        new JSONObject()
                                .put("active", true)
                                .put("role", role)
                                .put("capabilities", new JSONArray(java.util.Arrays.asList(caps))));
    }

    @Test
    public void availabilityMatchesVerifiedRoleAndWorkspaceEntitlements() throws Exception {
        JSONObject rep = profile("SDR", "leads:read", "assistant:query", "imports:write");
        assertTrue(WorkspaceTool.ASSISTANT.available(rep, false));
        assertTrue(WorkspaceTool.IMPORTS.available(rep, false));
        assertFalse(WorkspaceTool.HYGIENE.available(rep, false));
        assertFalse(WorkspaceTool.TEAM.available(rep, false));
        assertFalse(WorkspaceTool.EMAIL.available(rep, false));
        rep.put("emailBeta", true);
        assertTrue(WorkspaceTool.EMAIL.available(rep, false));
        assertFalse(WorkspaceTool.PEOPLE.available(rep, false));
        assertTrue(WorkspaceTool.PEOPLE.available(profile("Admin"), false));
        rep.getJSONObject("member").put("active", false);
        for (WorkspaceTool tool : WorkspaceTool.values()) assertFalse(tool.available(rep, false));
    }

    @Test
    public void onlyRoutesForTheOpenWorkspaceToolAreAvailable() {
        assertNotNull(
                WorkspaceTool.TEAM.route("GET", "/team/members/rep1/activities?cursor=p%2B%2F%3D"));
        assertNotNull(WorkspaceTool.IMPORTS.route("POST", "/imports/job1/commit"));
        assertNull(WorkspaceTool.EMAIL.route("POST", "/imports/job1/commit"));
        assertNull(WorkspaceTool.TEAM.route("PATCH", "/team"));
        for (String path :
                new String[] {
                    "https://other.invalid/team",
                    "//other.invalid/team",
                    "/team#fragment",
                    "/team/members/../activities",
                    "/team/members/%2f/activities",
                    "/team/members/./activities"
                }) assertNull(WorkspaceTool.TEAM.route("GET", path));
        assertNull(WorkspaceTool.ASSISTANT.route("POST", "/personal-access-tokens"));
        assertNull(WorkspaceTool.WORKSHEET.route("DELETE", "/leads/id"));
        assertNotNull(
                WorkspaceTool.LEAD_TOOLS.route("PATCH", "/leads/lead1/tasks/task1/assignment"));
    }
}
