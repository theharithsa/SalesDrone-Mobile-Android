package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import org.json.*;

import java.util.*;

final class WorkspaceResearch {
    private final NativeWorkspace screen;
    private static final String SCANS = "/lead-hygiene/scans",
            CHATS = "/lead-assistant/conversations",
            REQUESTS = "/lead-assistant/requests/";

    WorkspaceResearch(NativeWorkspace screen) {
        this.screen = screen;
    }

    void hygiene() {
        screen.show("Lead Hygiene");
        screen.detail(
                "Check shared contact details, missing information, and leads eligible for archive"
                    + " review.");
        if (!screen.host.demo && screen.host.has("hygiene:run")) {
            var archived = screen.check("Include archived leads", false);
            screen.primary(
                    "Run scan",
                    () ->
                            screen.write(
                                    "POST",
                                    SCANS,
                                    json("includeArchived", archived.isChecked()),
                                    v -> showScan(s(v, "id"))));
        }
        if (screen.host.demo) screen.detail("Sign in to scan your workspace.");
        screen.section("Scan history");
        screen.list(
                SCANS,
                "No scans yet.",
                v ->
                        screen.row(
                                first(v, "status", "title"),
                                join(date(v, "createdAt"), s(v, "scanned") + " reviewed"),
                                () -> showScan(s(v, "id"))));
    }

    private void showScan(String id) {
        screen.push(
                () -> {
                    screen.show("Scan results");
                    String path = SCANS + "/" + id;
                    screen.get(
                            path,
                            scan -> {
                                String status = s(scan, "status");
                                screen.row(
                                        human(status),
                                        join(
                                                s(scan, "scanned") + " leads reviewed",
                                                s(scan, "findings") + " findings"),
                                        null);
                                screen.detail(date(scan, "completedAt"));
                                screen.action("Refresh results", screen::refresh);
                                if ("Completed".equals(status) && screen.host.has("hygiene:ai"))
                                    screen.action(
                                            "Summarize findings",
                                            () ->
                                                    screen.write(
                                                            "POST",
                                                            path + "/summary",
                                                            version(scan),
                                                            v -> screen.refresh()));
                                var summary = obj(scan, "summary");
                                for (var t : objs(summary, "themes"))
                                    screen.row(
                                            first(t, "title", "label"),
                                            first(t, "detail", "text", "summary"),
                                            null);
                                screen.section("Findings");
                                screen.list(
                                        path + "/findings",
                                        "No findings on this page.",
                                        f -> {
                                            String title =
                                                    "SharedContact".equals(s(f, "kind"))
                                                            ? "Shared " + s(f, "field")
                                                            : human(s(f, "kind"));
                                            screen.row(
                                                    title,
                                                    join(
                                                            s(f, "value"),
                                                            s(f, "comparison"),
                                                            String.join(
                                                                    ", ", strings(f, "issues"))),
                                                    () ->
                                                            screen.push(
                                                                    () -> {
                                                                        screen.show(title);
                                                                        screen.detail(
                                                                                join(
                                                                                        s(
                                                                                                f,
                                                                                                "value"),
                                                                                        s(
                                                                                                f,
                                                                                                "comparison")));
                                                                        for (String issue :
                                                                                strings(
                                                                                        f,
                                                                                        "issues"))
                                                                            screen.detail(
                                                                                    human(issue));
                                                                        var evidence =
                                                                                obj(
                                                                                        f,
                                                                                        "archiveEvidence");
                                                                        if (evidence.length() > 0)
                                                                            screen.detail(
                                                                                    join(
                                                                                            date(
                                                                                                    evidence,
                                                                                                    "lastContactAt"),
                                                                                            s(
                                                                                                            evidence,
                                                                                                            "inactivityDays")
                                                                                                    + " days"
                                                                                                    + " of inactivity"));
                                                                        var leads =
                                                                                objs(f, "leads");
                                                                        if (f.optInt("count")
                                                                                > leads.size())
                                                                            screen.list(
                                                                                    path
                                                                                            + "/findings/"
                                                                                            + s(
                                                                                                    f,
                                                                                                    "id")
                                                                                            + "/leads",
                                                                                    "No accessible"
                                                                                        + " leads.",
                                                                                    screen::lead);
                                                                        else
                                                                            leads.forEach(
                                                                                    screen::lead);
                                                                    }));
                                        });
                                if (screen.host.has("hygiene:run"))
                                    screen.action(
                                            "Delete scan",
                                            () ->
                                                    screen.confirm(
                                                            "Delete scan history?",
                                                            "The report and its findings will be"
                                                                + " removed.",
                                                            "Delete",
                                                            () ->
                                                                    screen.write(
                                                                            "DELETE",
                                                                            path,
                                                                            version(scan),
                                                                            v -> screen.pop())));
                                if (List.of("Pending", "Running").contains(status)
                                        || "Pending".equals(s(scan, "summaryStatus")))
                                    screen.poll(4000);
                            });
                });
    }

    void assistant() {
        screen.show("Lead Assistant");
        if (screen.host.demo)
            screen.detail("Sign in to ask questions about your leads and view source records.");
        else screen.primary("New conversation", () -> screen.push(() -> compose(null)));
        screen.section("Conversations");
        screen.list(
                CHATS,
                "No conversations yet.",
                c ->
                        screen.row(
                                first(c, "title", "lastQuestion", "name").isEmpty()
                                        ? "Conversation"
                                        : first(c, "title", "lastQuestion", "name"),
                                date(c, "updatedAt"),
                                () -> screen.push(() -> chat(s(c, "id")))));
    }

    private void compose(JSONObject chat) {
        screen.show(chat == null ? "New conversation" : "Ask a question");
        var question = screen.input("Question about your leads", "", true);
        screen.primary(
                "Ask assistant",
                () -> {
                    String q = value(question);
                    if (q.isEmpty()) {
                        question.setError("Enter your question");
                        return;
                    }
                    if (chat == null) screen.write("POST", CHATS, json(), v -> ask(s(v, "id"), q));
                    else ask(s(chat, "id"), q);
                });
    }

    private void ask(String id, String text) {
        screen.write(
                "POST",
                CHATS + "/" + id + "/questions",
                json("question", text),
                v -> {
                    screen.replace(() -> chat(id));
                });
    }

    private void chat(String id) {
        String path = CHATS + "/" + id;
        screen.show("Conversation");
        screen.get(
                path + "/messages",
                p -> {
                    JSONObject c = obj(p, "conversation");
                    screen.detail(first(c, "title", "lastQuestion"));
                    screen.primary("Ask a question", () -> screen.push(() -> compose(c)));
                    screen.action("Refresh conversation", screen::refresh);
                    messages(path, p);
                    if (c.length() > 0)
                        screen.action(
                                "Delete conversation",
                                () ->
                                        screen.confirm(
                                                "Delete this conversation?",
                                                "Questions and answers will be removed.",
                                                "Delete",
                                                () ->
                                                        screen.write(
                                                                "DELETE",
                                                                path,
                                                                version(c),
                                                                v -> screen.open())));
                });
    }

    private void messages(String path, JSONObject p) {
        var list = objs(p, "items");
        list.sort(Comparator.comparing(r -> s(r, "createdAt")));
        boolean pending = false;
        for (var r : list) {
            screen.section(first(r, "question", "title"));
            String status = s(r, "status");
            screen.detail(join(human(status), date(r, "createdAt")));
            JSONObject a = obj(r, "answer");
            String id = s(r, "id");
            if (a.length() > 0) {
                screen.detail(first(a, "text", "summary", "headline"));
                var parts = objs(a, "parts");
                if (parts.isEmpty()) answer(id, a, -1);
                else for (int i = 0; i < parts.size(); i++) answer(id, parts.get(i), i);
            }
            if (List.of("Pending", "Running").contains(status)) {
                pending = true;
                screen.action(
                        "Cancel request",
                        () ->
                                screen.write(
                                        "POST",
                                        REQUESTS + id + "/cancel",
                                        version(r),
                                        v -> screen.refresh()));
            } else screen.detail(first(r, "error", "lastError"));
        }
        if (!s(p, "nextCursor").isEmpty())
            screen.action(
                    "Earlier messages",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show("Earlier messages");
                                        screen.get(
                                                query(
                                                        path + "/messages",
                                                        "cursor",
                                                        s(p, "nextCursor")),
                                                v -> messages(path, v));
                                    }));
        if (pending) screen.poll(4000);
    }

    private void answer(String id, JSONObject a, int part) {
        if (part >= 0) screen.detail(first(a, "text", "summary"));
        var groups = obj(a, "groups");
        for (String k : keys(groups)) screen.row(k, s(groups, k), null);
        var coverage = obj(a, "coverage");
        screen.detail(
                join(s(coverage, "cohort"), String.join(", ", strings(coverage, "filterSummary"))));
        for (var t : objs(a, "themes")) {
            screen.detail(s(t, "label"));
            for (var e : objs(t, "evidence")) screen.detail(s(e, "quote"));
        }
        for (var src : objs(a, "sources")) {
            String lead = first(src, "leadId", "id");
            screen.leadRow(
                    lead, s(src, "avatarId"),
                    first(src, "name", "label"),
                    s(src, "text"),
                    lead.isEmpty() ? null : () -> screen.host.jump("lead", lead));
        }
        if (a.optBoolean("hasResults"))
            screen.action(
                    "View results (" + a.optInt("count") + ")",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show("Results");
                                        String path = REQUESTS + id + "/leads";
                                        if (part >= 0)
                                            path = query(path, "part", Integer.toString(part));
                                        screen.list(
                                                path,
                                                "No matching results.",
                                                r -> {
                                                    if (!s(r, "leadId").isEmpty())
                                                        screen.leadRow(
                                                                s(r, "leadId"), s(r, "avatarId"),
                                                                first(r, "title", "name", "notes"),
                                                                s(r, "company"),
                                                                () ->
                                                                        screen.host.jump(
                                                                                "lead",
                                                                                s(r, "leadId")));
                                                    else screen.lead(r);
                                                });
                                    }));
    }
}
