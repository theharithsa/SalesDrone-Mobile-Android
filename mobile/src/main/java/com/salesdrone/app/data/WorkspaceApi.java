package com.salesdrone.app.data;

import org.json.JSONObject;

/** Rep workflows use the same server-shaped objects in a real or sample workspace. */
public interface WorkspaceApi {
    void leads(String field, String search, String cursor, Result<JSONObject> result);
    void lead(String id, Result<JSONObject> result);
    void activities(String id, String cursor, Result<JSONObject> result);
    void fieldOptions(Result<JSONObject> result);
    void tasks(String cursor, Result<JSONObject> result);
    void createLead(JSONObject body, String key, Result<JSONObject> result);
    void updateLead(String id, JSONObject body, String key, Result<JSONObject> result);
    void addActivity(String id, JSONObject body, String key, Result<JSONObject> result);
    void createTask(JSONObject body, String key, Result<JSONObject> result);
    void updateTask(String id, JSONObject body, String key, Result<JSONObject> result);
    void updateSharedTask(String leadId, String taskId, JSONObject body, String key, Result<JSONObject> result);
}
