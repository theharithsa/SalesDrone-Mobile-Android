package com.salesdrone.app.data;

import org.json.JSONObject;

/** Rep workflows use the same server-shaped objects in a real or sample workspace. */
public interface WorkspaceApi {
    /** Local sample workspaces keep their own lifecycle and do not share live responses. */
    default long dataVersion() { return -1; }
    default void invalidateReads() {}
    default boolean sameAccess(JSONObject profile) { return true; }
    enum SettingsResource { PREFERENCES, EMAIL, POLICY }
    void readSettings(SettingsResource resource, Result<JSONObject> result);
    void updateSettings(SettingsResource resource, JSONObject body, Result<JSONObject> result);
    void dashboard(Result<JSONObject> result);
    void dashboardInsights(Result<JSONObject> result);
    void leads(String field, String search, String cursor, Result<JSONObject> result);
    void leadsByStage(String field, String search, String stage, String cursor, Result<JSONObject> result);
    void companies(String search, String cursor, Result<JSONObject> result);
    void companyLeads(String name, String cursor, Result<JSONObject> result);
    void lead(String id, Result<JSONObject> result);
    enum LeadCollection {
        ACTIVITY("activities"), TASKS("tasks"), JOURNEY("journey"), FILES("attachments");
        public final String path;
        LeadCollection(String path) { this.path = path; }
    }
    void leadScore(String id, Result<JSONObject> result);
    void leadCollection(String id, LeadCollection collection, String cursor, Result<JSONObject> result);
    void activities(String id, String cursor, Result<JSONObject> result);
    void fieldOptions(Result<JSONObject> result);
    void emailThreads(String folder, String cursor, Result<JSONObject> result);
    void notifications(String cursor, Result<JSONObject> result);
    void setNotificationRead(String id, boolean read, Result<JSONObject> result);
    void task(String id, Result<JSONObject> result);
    void tasks(String cursor, Result<JSONObject> result);
    void createLead(JSONObject body, String key, Result<JSONObject> result);
    void updateLead(String id, JSONObject body, String key, Result<JSONObject> result);
    void addActivity(String id, JSONObject body, String key, Result<JSONObject> result);
    void createTask(JSONObject body, String key, Result<JSONObject> result);
    void deleteTask(String id, JSONObject body, String key, Result<JSONObject> result);
    void updateTask(String id, JSONObject body, String key, Result<JSONObject> result);
    void updateSharedTask(String leadId, String taskId, JSONObject body, String key, Result<JSONObject> result);
}
