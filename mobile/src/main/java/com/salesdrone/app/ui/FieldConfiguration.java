package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import org.json.*;

import java.util.*;

final class FieldConfiguration {
    private final NativeWorkspace screen;
    private final JSONObject config;

    FieldConfiguration(NativeWorkspace screen, JSONObject config) {
        this.screen = screen;
        this.config = config;
    }

    void open() {
        switch (screen.host.tool) {
            case FIELDS -> definitions();
            case CHOICES -> choices();
            case HEADER -> layout(true);
            default -> layout(false);
        }
    }

    private void save(String key, Object val) {
        save(json(key, val));
    }

    private void save(JSONObject part) {
        put(part, "values", part.has("values") ? obj(part, "values") : obj(config, "values"));
        put(part, "expectedVersion", config.optInt("version"));
        screen.write(
                "PATCH",
                "/field-options",
                part,
                v -> {
                    screen.host.fields = v;
                    screen.notice("Field settings saved");
                    screen.open();
                });
    }

    private List<String> standard() {
        var list = keys(obj(config, "labels"));
        for (int i = 1; i <= 4; i++) list.add("followUp" + i);
        return list;
    }

    private void definitions() {
        screen.primary("Add custom field", () -> screen.push(() -> custom(null)));
        screen.action(
                "Field order",
                () -> screen.host.openSettings(com.salesdrone.app.data.WorkspaceTool.FIELD_ORDER));
        screen.action(
                "Lead page header",
                () -> screen.host.openSettings(com.salesdrone.app.data.WorkspaceTool.HEADER));
        screen.section("Built-in fields");
        for (String k : standard())
            screen.row(
                    LeadFields.label(config, k),
                    LeadFields.visible(config, k) ? "Visible" : "Hidden",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show(LeadFields.label(config, k));
                                        var labels = copy(obj(config, "labels"));
                                        var name =
                                                labels.has(k)
                                                        ? screen.input(
                                                                "Field label", s(labels, k), false)
                                                        : null;
                                        var visible =
                                                screen.check(
                                                        "Show this field",
                                                        LeadFields.visible(config, k));
                                        visible.setEnabled(!k.equals("enquiryDate"));
                                        screen.primary(
                                                "Save field",
                                                () -> {
                                                    var hidden = strings(config, "hiddenFields");
                                                    hidden.remove(k);
                                                    if (!visible.isChecked()) hidden.add(k);
                                                    if (name != null) put(labels, k, value(name));
                                                    save(
                                                            json(
                                                                    "labels",
                                                                    labels,
                                                                    "hiddenFields",
                                                                    new JSONArray(hidden)));
                                                });
                                    }));
        screen.section("Custom fields");
        for (var f : LeadFields.custom(config))
            if (!f.optBoolean("deleted"))
                screen.row(
                        s(f, "label"),
                        join(
                                human(s(f, "type")),
                                f.optBoolean("required") ? "Required" : "Optional"),
                        () -> screen.push(() -> custom(f)));
    }

    private void custom(JSONObject existing) {
        boolean add = existing == null;
        var f =
                add
                        ? json("id", "cf_" + UUID.randomUUID().toString().replace("-", ""))
                        : copy(existing);
        screen.show(add ? "New custom field" : s(f, "label"));
        var name = screen.input("Label", s(f, "label"), false);
        var types =
                List.of(
                        "text",
                        "textarea",
                        "number",
                        "date",
                        "phone",
                        "select",
                        "multiSelect",
                        "checkbox");
        var labels =
                List.of(
                        "Short text",
                        "Long text",
                        "Number",
                        "Date",
                        "Phone",
                        "Single choice",
                        "Multiple choice",
                        "Checkbox");
        var type =
                screen.choose(
                        "Field type", labels, labels.get(Math.max(0, types.indexOf(s(f, "type")))));
        if (!add) type.setEnabled(false);
        var opts =
                screen.input(
                        "Choices, one per line", String.join("\n", strings(f, "options")), true);
        var required = screen.check("Required", f.optBoolean("required"));
        screen.primary(
                "Save field",
                () -> {
                    if (value(name).isEmpty()) {
                        name.setError("Enter a label");
                        return;
                    }
                    String t = types.get(type.getSelectedItemPosition());
                    put(f, "label", value(name));
                    put(f, "type", t);
                    put(
                            f,
                            "options",
                            new JSONArray(
                                    t.equals("select") || t.equals("multiSelect")
                                            ? Arrays.stream(value(opts).split("\\n"))
                                                    .map(String::trim)
                                                    .filter(v -> !v.isEmpty())
                                                    .collect(java.util.stream.Collectors.toList())
                                            : List.of()));
                    put(f, "required", required.isChecked());
                    put(f, "deleted", false);
                    saveCustom(f);
                });
        if (!add)
            screen.action(
                    "Remove field",
                    () ->
                            screen.confirm(
                                    "Remove this field?",
                                    s(f, "label") + " will be removed from entry forms.",
                                    "Remove",
                                    () -> {
                                        put(f, "deleted", true);
                                        saveCustom(f);
                                    }));
    }

    private void saveCustom(JSONObject field) {
        var rows = new JSONArray();
        boolean found = false;
        for (var f : LeadFields.custom(config)) {
            boolean same = s(f, "id").equals(s(field, "id"));
            found |= same;
            rows.put(same ? field : f);
        }
        if (!found) rows.put(field);
        save("customFields", rows);
    }

    private void choices() {
        var values = obj(config, "values");
        for (String key : keys(values))
            screen.row(
                    LeadFields.label(config, key),
                    strings(values, key).size() + " choices",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show(LeadFields.label(config, key));
                                        var edit =
                                                screen.input(
                                                        "Choices, one per line",
                                                        String.join("\n", strings(values, key)),
                                                        true);
                                        screen.primary(
                                                "Save choices",
                                                () -> {
                                                    var v = copy(values);
                                                    put(
                                                            v,
                                                            key,
                                                            new JSONArray(
                                                                    Arrays.stream(
                                                                                    value(edit)
                                                                                            .split(
                                                                                                    "\\n"))
                                                                            .map(String::trim)
                                                                            .filter(
                                                                                    s ->
                                                                                            !s
                                                                                                    .isEmpty())
                                                                            .collect(
                                                                                    java.util.stream
                                                                                            .Collectors
                                                                                            .toList())));
                                                    save("values", v);
                                                });
                                    }));
    }

    private void layout(boolean header) {
        String key = header ? "headerFields" : "fieldOrder";
        List<String> all = new ArrayList<>(keys(obj(config, "labels")));
        if (!all.contains("createdAt")) all.add("createdAt");
        all.removeIf(k -> !LeadFields.visible(config, k));
        for (var f : LeadFields.custom(config)) if (!f.optBoolean("deleted")) all.add(s(f, "id"));
        var selected = new ArrayList<>(strings(config, key));
        selected.retainAll(all);
        if (!header) for (String k : all) if (!selected.contains(k)) selected.add(k);
        renderLayout(header, key, all, selected);
    }

    private void renderLayout(boolean header, String key, List<String> all, List<String> selected) {
        screen.show(header ? "Lead page header" : "Field order");
        screen.detail(
                header
                        ? "Choose up to six fields to show at the top of each lead."
                        : "Choose a field to move it up or down.");
        if (header && selected.size() < 6)
            screen.action(
                    "Add header field",
                    () -> {
                        var available = new ArrayList<>(all);
                        available.removeAll(selected);
                        screen.choices(
                                "Choose a field",
                                available.stream()
                                        .map(k -> LeadFields.label(config, k))
                                        .collect(java.util.stream.Collectors.toList()),
                                i -> {
                                    selected.add(available.get(i));
                                    renderLayout(header, key, all, selected);
                                });
                    });
        for (int i = 0; i < selected.size(); i++) {
            int index = i;
            String label = LeadFields.label(config, selected.get(i));
            screen.row(
                    label,
                    "Position " + (i + 1),
                    () -> {
                        List<String> options = new ArrayList<>();
                        if (index > 0) options.add("Move up");
                        if (index + 1 < selected.size()) options.add("Move down");
                        if (header) options.add("Remove");
                        screen.choices(
                                label,
                                options,
                                j -> {
                                    switch (options.get(j)) {
                                        case "Move up" ->
                                                Collections.swap(selected, index, index - 1);
                                        case "Move down" ->
                                                Collections.swap(selected, index, index + 1);
                                        default -> selected.remove(index);
                                    }
                                    renderLayout(header, key, all, selected);
                                });
                    });
        }
        screen.primary("Save layout", () -> save(key, new JSONArray(selected)));
        screen.action(
                "Restore default layout",
                () ->
                        screen.confirm(
                                "Restore the default layout?",
                                "This will replace the saved field arrangement.",
                                "Restore",
                                () -> save(key, new JSONArray())));
    }
}
