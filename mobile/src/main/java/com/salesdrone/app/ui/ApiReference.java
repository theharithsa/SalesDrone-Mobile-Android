package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import org.json.*;

import java.io.*;
import java.util.*;

/** Read-only developer reference generated from SalesDrone's published OpenAPI contract. */
final class ApiReference {
    private final NativeWorkspace screen;
    private JSONObject contract;

    ApiReference(NativeWorkspace screen) {
        this.screen = screen;
    }

    void open() {
        screen.show("API reference");
        try {
            if (contract == null)
                try (var reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        screen.host.getAssets().open("api-reference.json"),
                                        java.nio.charset.StandardCharsets.UTF_8))) {
                    StringBuilder text = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) text.append(line);
                    contract = new JSONObject(text.toString());
                }
        } catch (Exception e) {
            screen.error("The API reference could not be loaded.");
            return;
        }
        screen.detail("SalesDrone REST API " + s(contract, "version"));
        var terms = screen.input("Find an endpoint", "", false);
        screen.action(
                "Search endpoints",
                () -> {
                    String term = value(terms).toLowerCase(Locale.ROOT);
                    screen.push(() -> operations("Search results", term, ""));
                });
        var groups = new TreeSet<String>();
        for (var o : objs(contract, "operations")) groups.add(s(o, "group"));
        screen.section("Resources");
        for (String group : groups)
            screen.row(
                    human(group), "", () -> screen.push(() -> operations(human(group), "", group)));
    }

    private void operations(String title, String query, String group) {
        screen.show(title);
        int found = 0;
        for (var o : objs(contract, "operations")) {
            String label = s(o, "method") + " " + s(o, "path");
            if (!group.isEmpty() && !s(o, "group").equals(group)
                    || !label.toLowerCase(Locale.ROOT).contains(query)) continue;
            found++;
            screen.row(label, s(o, "scope"), () -> screen.push(() -> operation(o)));
        }
        if (found == 0) screen.detail("No matching endpoints.");
    }

    private void operation(JSONObject o) {
        screen.show(s(o, "method") + " " + s(o, "path"));
        screen.detail(s(o, "description"));
        if (!s(o, "scope").isEmpty()) screen.row("Token scope", s(o, "scope"), null);
        if (!objs(o, "parameters").isEmpty()) {
            screen.section("Parameters");
            for (var p : objs(o, "parameters"))
                screen.row(
                        s(p, "name"),
                        join(s(p, "in"), p.optBoolean("required") ? "Required" : "Optional"),
                        null);
        }
        if (!strings(o, "body").isEmpty()) {
            screen.section("Request fields");
            screen.detail(String.join(", ", strings(o, "body")));
        }
        screen.section("Responses");
        JSONObject responses = obj(o, "responses");
        for (String code : keys(responses)) screen.row(code, s(responses, code), null);
    }
}
