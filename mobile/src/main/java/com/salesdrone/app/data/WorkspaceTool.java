package com.salesdrone.app.data;

import android.net.Uri;

import com.salesdrone.app.telemetry.Telemetry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;

/** Each native workspace destination grants access to a specific set of API operations. */
public enum WorkspaceTool {
    LEAD_TOOLS("lead-tools", "Lead tools", "leads:read", false),
    WORKSHEET("worksheet", "Lead worksheet", "leads:read", true),
    DEVICES("notifications", "Notifications & devices", "leads:read", false),
    DEVELOPER("developer", "Developer settings", "admin", false),
    DASHBOARD("dashboard", "Pipeline report", "leads:read", true),
    TEAM("team", "Team", "admin", false),
    HYGIENE("hygiene", "Lead Hygiene", "hygiene:read", false),
    ASSISTANT("assistant", "Lead Assistant", "assistant:query", false),
    EMAIL("email", "Email", "email-beta", false),
    IMPORTS("imports", "Import enquiries", "imports", true),
    ARCHIVES("archives", "Archives", "leads:read", false),
    FIELDS("fields", "Field definitions", "admin", true),
    FIELD_ORDER("field-order", "Field order", "admin", true),
    HEADER("lead-header", "Lead page header", "admin", true),
    CHOICES("choices", "Choice lists", "admin", true),
    INSIGHTS("ai", "Dashboard insights", "admin", false),
    SCORING("scoring", "Lead scoring", "admin", false),
    RESEARCH("research", "Lead research", "admin", true),
    PEOPLE("access", "People & access", "admin", false),
    DATA("data", "Lead data management", "admin", false),
    WORKSPACE_EMAIL("email-workspace", "Email notifications", "admin", false);
    public final String slug, title;
    public final boolean needsFields;
    private final String access;

    WorkspaceTool(String slug, String title, String access, boolean needsFields) {
        this.slug = slug;
        this.title = title;
        this.access = access;
        this.needsFields = needsFields;
    }

    public static WorkspaceTool from(String slug) {
        for (WorkspaceTool tool : values()) if (tool.slug.equals(slug)) return tool;
        return null;
    }

    public boolean available(JSONObject profile, boolean demo) {
        JSONObject member = profile == null ? null : profile.optJSONObject("member");
        if (member == null || !member.optBoolean("active")) return false;
        if (demo)
            return this == LEAD_TOOLS
                    || this == WORKSHEET
                    || this == DASHBOARD
                    || this == TEAM
                    || this == HYGIENE
                    || this == ASSISTANT
                    || this == IMPORTS;
        return switch (access) {
            case "admin" -> "Admin".equals(member.optString("role"));
            case "email-beta" -> profile.optBoolean("emailBeta") && has(member, "leads:read");
            case "imports" -> has(member, "imports:read") || has(member, "imports:write");
            default -> has(member, access);
        };
    }

    public static boolean has(JSONObject member, String capability) {
        JSONArray values = member == null ? null : member.optJSONArray("capabilities");
        if (values != null)
            for (int i = 0; i < values.length(); i++)
                if (capability.equals(values.optString(i))) return true;
        return false;
    }

    public Uri route(String method, String relative) {
        if (relative == null
                || relative.length() > 32768
                || !relative.startsWith("/")
                || relative.startsWith("//")) return null;
        Uri uri = Uri.parse(relative);
        if (uri.isAbsolute()
                || uri.getAuthority() != null
                || uri.getFragment() != null
                || uri.getEncodedPath() == null
                || uri.getEncodedPath().contains("%")
                || Arrays.asList(uri.getEncodedPath().split("/", -1)).contains("..")
                || Arrays.asList(uri.getEncodedPath().split("/", -1)).contains(".")) return null;
        return Telemetry.permits(slug, method, uri.getEncodedPath()) ? uri : null;
    }
}
