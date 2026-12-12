package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.graphics.Typeface;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;

import org.json.*;

import java.util.*;
import java.util.function.Consumer;

final class WorkspaceMail {
    private final NativeWorkspace screen;
    private String folder = "all";

    WorkspaceMail(NativeWorkspace screen) {
        this.screen = screen;
    }

    void inbox() {
        screen.show("Email");
        screen.primary(
                "Compose email",
                () -> chooseLead("Choose recipient", l -> screen.replace(() -> compose(l, null))));
        List<String>
                ids =
                        screen.host.admin()
                                ? List.of("all", "unread", "sent", "unlinked")
                                : List.of("all", "unread", "sent"),
                names =
                        screen.host.admin()
                                ? List.of("All conversations", "Unread", "Sent", "Unlinked")
                                : List.of("All conversations", "Unread", "Sent");
        screen.action(
                names.get(ids.indexOf(folder)),
                () ->
                        screen.choices(
                                "Mailbox",
                                names,
                                i -> {
                                    folder = ids.get(i);
                                    screen.refresh();
                                }));
        screen.section("Conversations");
        screen.list(
                "/email/threads?filter=" + folder,
                "No conversations in this mailbox.",
                t ->
                        screen.row(
                                (t.optBoolean("unread") ? "Unread · " : "") + s(t, "subject"),
                                join(s(t, "correspondent"), s(t, "preview"), date(t, "updatedAt")),
                                () -> screen.push(() -> thread(s(t, "id")))));
    }

    private void chooseLead(String title, Consumer<JSONObject> selected) {
        screen.push(
                () -> {
                    screen.show(title);
                    var search = screen.input("Name, company, phone or email", "", false);
                    screen.primary(
                            "Search leads",
                            () -> {
                                screen.clean();
                                String q = value(search);
                                screen.push(
                                        () -> {
                                            screen.show("Matching leads");
                                            screen.list(
                                                    query("/leads?limit=25", "search", q),
                                                    "No matching leads.",
                                                    l ->
                                                            screen.row(
                                                                    first(l, "name", "company"),
                                                                    join(
                                                                            s(l, "company"),
                                                                            s(l, "email")),
                                                                    () -> selected.accept(l)));
                                        });
                            });
                });
    }

    private void thread(String id) {
        String path = "/email/threads/" + id;
        screen.show("Conversation");
        screen.get(
                path,
                t -> {
                    screen.show(s(t, "subject"));
                    screen.detail(s(t, "correspondent"));
                    JSONObject l = obj(t, "lead");
                    if (l.length() > 0)
                        screen.row(
                                s(l, "name"),
                                "Linked lead",
                                () -> screen.host.jump("lead", s(l, "id")));
                    if (t.optBoolean("canSend"))
                        screen.primary("Reply", () -> screen.push(() -> compose(l, t)));
                    messages(t);
                    if (!s(t, "nextCursor").isEmpty()) older(path, s(t, "nextCursor"));
                    if (screen.host.admin()) {
                        screen.action("Manage lead link", () -> screen.push(() -> link(t)));
                        screen.action(
                                "Delete conversation",
                                () ->
                                        screen.ask(
                                                "Delete conversation",
                                                "Type DELETE",
                                                "",
                                                text -> {
                                                    if (text.equals("DELETE"))
                                                        screen.write(
                                                                "DELETE",
                                                                path,
                                                                json(
                                                                        "expectedVersion",
                                                                        t.optInt("version"),
                                                                        "confirmation",
                                                                        text),
                                                                v -> screen.open());
                                                    else screen.error("Enter DELETE to confirm.");
                                                }));
                    }
                    if (t.optBoolean("unread"))
                        screen.write(
                                "PATCH",
                                path + "/read",
                                json("latestMessageId", s(t, "latestMessageId")),
                                v -> {});
                });
    }

    private void older(String path, String cursor) {
        screen.action(
                "Earlier messages",
                () ->
                        screen.push(
                                () -> {
                                    screen.show("Earlier messages");
                                    screen.get(
                                            query(path, "cursor", cursor),
                                            p -> {
                                                messages(p);
                                                if (!s(p, "nextCursor").isEmpty())
                                                    older(path, s(p, "nextCursor"));
                                            });
                                }));
    }

    private void messages(JSONObject t) {
        for (var m : objs(t, "messages")) {
            screen.section("inbound".equals(s(m, "direction")) ? "Received" : "Sent");
            screen.detail(join(date(m, "createdAt"), s(m, "state")));
            TextView body = screen.w.text("", 16, screen.w.ink, false);
            String html = s(m, "html");
            body.setText(
                    html.isEmpty()
                            ? s(m, "body")
                            : Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT));
            body.setTextIsSelectable(true);
            screen.w.add(screen.content, body, 6);
            if (m.optBoolean("attachments"))
                screen.detail("The original message contained attachments.");
            if (m.optBoolean("truncated")) screen.detail("Message shortened by the mail service.");
        }
    }

    private void compose(JSONObject l, JSONObject thread) {
        boolean reply = thread != null;
        screen.show(reply ? "Reply" : "Compose email");
        screen.detail(reply ? s(thread, "correspondent") : join(s(l, "name"), s(l, "email")));
        EditText subject = reply ? null : screen.input("Subject", "", false);
        EditText msg = screen.input("Message", "", true);
        msg.setMinLines(6);
        LinearLayout tools = screen.w.row();
        for (String label : List.of("Bold", "Italic", "Underline")) {
            var b = screen.w.button(label, false, () -> style(msg, label));
            tools.addView(b, screen.w.grow());
        }
        screen.w.add(screen.content, tools, 6);
        screen.primary(
                "Send email",
                () -> {
                    String text = value(msg);
                    if (text.isBlank()) {
                        msg.setError("Enter a message");
                        return;
                    }
                    if (subject != null && value(subject).isEmpty()) {
                        subject.setError("Enter a subject");
                        return;
                    }
                    if (text.length() > 16000) {
                        msg.setError("Keep the message under 16,000 characters");
                        return;
                    }
                    var body = json("body", text);
                    if (msg.getText()
                                    .getSpans(
                                            0,
                                            msg.length(),
                                            android.text.style.CharacterStyle.class)
                                    .length
                            > 0)
                        put(
                                body,
                                "html",
                                Html.toHtml(
                                        msg.getText(), Html.TO_HTML_PARAGRAPH_LINES_INDIVIDUAL));
                    if (reply) put(body, "expectedVersion", thread.optInt("version"));
                    else {
                        put(body, "subject", value(subject));
                        put(body, "leadId", s(l, "id"));
                    }
                    screen.write(
                            "POST",
                            reply
                                    ? "/email/threads/" + s(thread, "id") + "/replies"
                                    : "/email/threads",
                            body,
                            v -> {
                                screen.notice("Message queued");
                                String id = s(v, "threadId");
                                screen.open();
                                if (!id.isEmpty()) screen.push(() -> thread(id));
                            });
                });
    }

    private void style(EditText edit, String label) {
        int a = edit.getSelectionStart(), b = edit.getSelectionEnd();
        if (a < 0 || a == b) {
            screen.notice("Select the text to format");
            edit.requestFocus();
            return;
        }
        int start = Math.min(a, b), end = Math.max(a, b);
        Object span =
                label.equals("Underline")
                        ? new UnderlineSpan()
                        : new StyleSpan(label.equals("Bold") ? Typeface.BOLD : Typeface.ITALIC);
        edit.getText().setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void link(JSONObject t) {
        screen.show("Link conversation");
        String path = "/email/threads/" + s(t, "id");
        Consumer<JSONObject> save =
                l ->
                        screen.confirm(
                                "Save lead link?",
                                l == null
                                        ? "This conversation will move to the unlinked inbox."
                                        : "Members with access to "
                                                + s(l, "name")
                                                + " will see this conversation.",
                                "Save",
                                () ->
                                        screen.write(
                                                "PATCH",
                                                path + "/lead",
                                                json(
                                                        "leadId",
                                                        l == null ? null : s(l, "id"),
                                                        "expectedVersion",
                                                        t.optInt("version")),
                                                v -> {
                                                    screen.open();
                                                    screen.push(() -> thread(s(t, "id")));
                                                }));
        screen.action("Find a lead", () -> chooseLead("Link to a lead", save));
        if (!t.isNull("lead")) screen.action("Remove lead link", () -> save.accept(null));
        else
            screen.get(
                    path + "/match",
                    v -> {
                        JSONObject l = v.optJSONObject("lead");
                        if (l != null)
                            screen.row(s(l, "name"), "Suggested lead", () -> save.accept(l));
                    });
    }
}
