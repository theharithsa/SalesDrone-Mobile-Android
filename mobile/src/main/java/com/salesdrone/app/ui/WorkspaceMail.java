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

    void open() {
        var host = screen.host;
        String record = host.getIntent().getStringExtra("record");
        if ("new".equals(host.section)) {
            recipients("Choose recipient", this::selectRecipient);
        } else if (record != null && record.matches("[a-zA-Z0-9_:-]{1,128}") && "thread".equals(host.section)) {
            thread(record);
        } else if (record != null && record.matches("[a-zA-Z0-9_:-]{1,128}") && "compose".equals(host.section)) {
            screen.show("New email");
            host.mailRecipient(record, lead -> screen.replace(() -> compose(lead, null)));
        } else inbox();
    }

    void inbox() {
        screen.show("Email");
        screen.primary(
                "Compose email",
                () -> chooseLead("Choose recipient", this::selectRecipient));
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
                        screen.leadRow(
                                s(t.optJSONObject("lead"), "id"), s(t.optJSONObject("lead"), "avatarId"),
                                (t.optBoolean("unread") ? "Unread · " : "") + s(t, "subject"),
                                join(s(t, "correspondent"), s(t, "preview"), date(t, "updatedAt")),
                                () -> screen.push(() -> thread(s(t, "id")))));
    }

    private void chooseLead(String title, Consumer<JSONObject> selected) {
        screen.push(() -> recipients(title, selected));
    }

    private void selectRecipient(JSONObject lead) {
        if (s(lead, "email").isEmpty() || lead.optBoolean("archived")
                || lead.optBoolean("doNotContact") || lead.optBoolean("needsReview")) {
            screen.notice("Choose an active lead with an available email address.");
            return;
        }
        screen.replace(() -> compose(lead, null));
    }

    private void recipients(String title, Consumer<JSONObject> selected) {
        recipients(title, selected, "");
    }

    private void recipients(String title, Consumer<JSONObject> selected, String term) {
        screen.show(title);
        var row = screen.w.row();
        var search = screen.w.search("Search leads", term);
        row.addView(search, screen.w.grow());
        Runnable find = () -> {
            String q = value(search);
            screen.replace(() -> recipients(title, selected, q));
        };
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            find.run();
            return true;
        });
        var button = screen.w.iconButton(com.salesdrone.app.R.drawable.ui_arrow, "Find leads", screen.w.blue, true, find);
        var params = new LinearLayout.LayoutParams(screen.w.dp(48), screen.w.dp(48));
        params.setMarginStart(screen.w.dp(8));
        row.addView(button, params);
        screen.w.add(screen.content, row, 15);
        screen.section(term.isEmpty() ? "Leads" : "Matching leads");
        String path = "/leads?limit=25";
        screen.list(term.isEmpty() ? path : query(path, "search", term), "No matching leads.",
                l -> screen.leadRow(s(l, "id"), s(l, "avatarId"), first(l, "name", "company"),
                        join(s(l, "company"), s(l, "email")), () -> selected.accept(l)));
    }

    private void showConversation(String id) {
        if (screen.host.section == null) {
            screen.open();
            screen.push(() -> thread(id));
        } else screen.resetTo(() -> thread(id));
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
                        screen.leadRow(
                                s(l, "id"), s(l, "avatarId"),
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
                                                                v -> finishConversation());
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
        screen.show(reply ? "Reply" : "New email", true);
        if (!s(l, "id").isEmpty()) {
            screen.leadRow(s(l, "id"), s(l, "avatarId"), s(l, "name"),
                    reply ? s(thread, "correspondent") : s(l, "email"), null);
        } else screen.detail(reply ? s(thread, "correspondent") : s(l, "email"));
        EditText subject = reply ? null : screen.input("Subject", "", false);
        EditText msg = screen.input("Message", "", true);
        msg.setHint("Write a message");
        msg.setMinLines(7);
        LinearLayout tools = screen.w.row();
        for (String label : List.of("Bold", "Italic", "Underline")) {
            var b = screen.w.button(label, false, () -> style(msg, label));
            b.setContentDescription(label);
            b.setTooltipText(label);
            b.setText(label.substring(0, 1));
            b.setTextSize(18);
            if (label.equals("Underline")) b.setPaintFlags(b.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            else b.setTypeface(b.getTypeface(), label.equals("Italic") ? Typeface.ITALIC : Typeface.BOLD);
            screen.w.pad(b, 4, 7, 4, 7);
            tools.addView(b, screen.w.slot(tools.getChildCount() == 0 ? 0 : 6));
        }
        screen.w.add(screen.content, tools, 6);
        screen.submitInBar(
                "Send",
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
                                if (id.isEmpty()) finishConversation();
                                else showConversation(id);
                            });
                });
    }

    private void finishConversation() {
        if (screen.host.section == null) screen.open();
        else screen.host.finish();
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
                                                v -> showConversation(s(t, "id"))));
        screen.action("Find a lead", () -> chooseLead("Link to a lead", save));
        if (!t.isNull("lead")) screen.action("Remove lead link", () -> save.accept(null));
        else
            screen.get(
                    path + "/match",
                    v -> {
                        JSONObject l = v.optJSONObject("lead");
                        if (l != null)
                            screen.leadRow(s(l, "id"), s(l, "avatarId"), s(l, "name"), "Suggested lead", () -> save.accept(l));
                    });
    }
}
