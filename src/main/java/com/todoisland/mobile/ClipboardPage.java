package com.todoisland.mobile;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

final class ClipboardPage extends LinearLayout {
    static final String HISTORY = "clipboard";
    private final MainActivity activity;
    private final Store store;
    private final LinearLayout entries;
    private final EditText search;
    private final CheckBox favorites;

    ClipboardPage(MainActivity activity, Store store, Bundle filterState) {
        super(activity);
        this.activity = activity;
        this.store = store;
        setOrientation(VERTICAL);
        LinearLayout card = Ui.card(activity);
        card.addView(Ui.label(activity, "剪贴板历史", 20, Ui.INK, true));
        Ui.gap(card, 10);
        card.addView(Ui.button(activity, "保存当前文字", true, () -> PrivacyNotice.requireClipboard(activity, store, this::capture)));
        Ui.gap(card, 9);
        search = Ui.input(activity, "搜索已存文字", false);
        if (filterState != null) search.setText(filterState.getString("query", ""));
        card.addView(search);
        LinearLayout filter = Ui.row(activity);
        favorites = new CheckBox(activity);
        favorites.setText("只看收藏");
        if (filterState != null) favorites.setChecked(filterState.getBoolean("favorites"));
        Ui.weight(filter, favorites);
        filter.addView(Ui.button(activity, "清空历史", false, this::clear));
        card.addView(filter);
        addView(card);
        Ui.gap(this, 10);
        entries = Ui.column(activity);
        addView(entries);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        favorites.setOnCheckedChangeListener((v, selected) -> refresh());
        refresh();
    }

    Bundle saveFilter() {
        Bundle state = new Bundle();
        state.putString("query", search.getText().toString());
        state.putBoolean("favorites", favorites.isChecked());
        return state;
    }

    private static JSONArray history(Store store) {
        try { return new JSONArray(store.prefs.getString(HISTORY, "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    static boolean save(Store store, String text) {
        if (text.trim().isEmpty() || text.length() > 20_000) return false;
        JSONArray old = history(store), updated = new JSONArray();
        boolean starred = false;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && text.equals(item.optString("text"))) starred = item.optBoolean("star");
        }
        try { updated.put(new JSONObject().put("text", text).put("star", starred)); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null || text.equals(item.optString("text"))) continue;
            if (updated.length() < 200 || item.optBoolean("star")) updated.put(item);
        }
        store.prefs.edit().putString(HISTORY, updated.toString()).apply();
        return true;
    }

    static String readText(Context c) {
        ClipboardManager clipboard = c.getSystemService(ClipboardManager.class);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "";
        CharSequence text = clip.getItemAt(0).getText();
        return text == null ? "" : text.toString();
    }

    static void copy(Context c, String text) {
        ClipboardManager clip = c.getSystemService(ClipboardManager.class);
        if (clip != null) clip.setPrimaryClip(ClipData.newPlainText("待办岛", text));
    }

    private void capture() {
        if (save(store, readText(activity))) {
            refresh();
            activity.toast("已保存文字");
        } else activity.toast("剪贴板没有可保存的文字，或文字超过 20,000 字");
    }

    private void clear() {
        new AlertDialog.Builder(activity).setTitle("清空剪贴板历史")
                .setMessage("将删除应用中保存的文字和收藏。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    store.prefs.edit().remove(HISTORY).apply();
                    refresh();
                }).show();
    }

    private void editItem(String text, boolean remove) {
        JSONArray items = history(store);
        for (int i = 0; i < items.length(); i++) {
            JSONObject entry = items.optJSONObject(i);
            if (entry == null || !text.equals(entry.optString("text"))) continue;
            if (remove) items.remove(i);
            else {
                try { entry.put("star", !entry.optBoolean("star")); }
                catch (JSONException impossible) { throw new IllegalStateException(impossible); }
            }
            store.prefs.edit().putString(HISTORY, items.toString()).apply();
            refresh();
            return;
        }
    }

    private void makeTask(String source, boolean batch) {
        String text = source.trim();
        int limit = batch ? QuickAddActivity.BATCH_INPUT_LIMIT : QuickAddActivity.TITLE_LIMIT;
        if (text.length() <= limit) {
            openQuickAdd(text, batch);
            return;
        }
        LinearLayout form = Ui.column(activity);
        form.addView(Ui.label(activity, "原文保留在剪贴板。请选择要转为待办的片段，最多 " + limit + " 字。", 13, Ui.MUTED, false));
        Ui.gap(form, 8);
        EditText excerpt = Ui.input(activity, "待办片段", true);
        excerpt.setMinLines(5);
        excerpt.setMaxLines(8);
        excerpt.setText(text);
        form.addView(excerpt, Ui.MATCH, Ui.WRAP);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("选取待办文字")
                .setView(TaskDialogs.scroll(form)).setNegativeButton("取消", null)
                .setPositiveButton("用选中文字", null).create();
        dialog.setOnShowListener(unused -> {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            excerpt.requestFocus();
            excerpt.setSelection(0, Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int start = Math.min(excerpt.getSelectionStart(), excerpt.getSelectionEnd());
                int end = Math.max(excerpt.getSelectionStart(), excerpt.getSelectionEnd());
                String chosen = start < 0 ? "" : excerpt.getText().subSequence(start, end).toString().trim();
                if (chosen.isEmpty() || chosen.length() > limit) {
                    excerpt.setError("请选择 1–" + limit + " 字");
                    return;
                }
                dialog.dismiss();
                openQuickAdd(chosen, batch);
            });
        });
        dialog.show();
    }

    private void openQuickAdd(String text, boolean batch) {
        activity.startActivity(new Intent(activity, QuickAddActivity.class).setAction(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(QuickAddActivity.BY_LINE, batch));
    }

    private void refresh() {
        entries.removeAllViews();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        JSONArray history = history(store);
        for (int i = 0; i < history.length(); i++) {
            JSONObject entry = history.optJSONObject(i);
            if (entry == null) continue;
            String value = entry.optString("text");
            boolean star = entry.optBoolean("star");
            if (favorites.isChecked() && !star || !value.toLowerCase(Locale.ROOT).contains(query)) continue;
            LinearLayout row = Ui.card(activity);
            TextView text = Ui.label(activity, value, 14, Ui.INK, false);
            text.setMaxLines(4);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setOnClickListener(v -> { copy(activity, value); activity.toast("已复制"); });
            row.addView(text);
            Ui.gap(row, 8);
            LinearLayout actions = Ui.row(activity);
            Ui.weight(actions, Ui.button(activity, "转为待办", false, () -> makeTask(value, false)));
            Ui.gap(actions, 6);
            actions.addView(Ui.button(activity, "复制", false, () -> {
                copy(activity, value);
                activity.toast("已复制");
            }));
            Ui.gap(actions, 6);
            TextView more = Ui.button(activity, "⋯", false, () -> {});
            more.setTextSize(20);
            more.setContentDescription("剪贴板操作");
            more.setOnClickListener(v -> {
                PopupMenu menu = new PopupMenu(activity, more);
                if (QuickAddActivity.taskLines(value).size() > 1) {
                    menu.getMenu().add("按行转为待办").setOnMenuItemClickListener(item -> {
                        makeTask(value, true);
                        return true;
                    });
                }
                menu.getMenu().add(star ? "取消收藏" : "收藏").setOnMenuItemClickListener(item -> {
                    editItem(value, false);
                    return true;
                });
                menu.getMenu().add("删除").setOnMenuItemClickListener(item -> {
                    editItem(value, true);
                    return true;
                });
                menu.show();
            });
            actions.addView(more, Ui.dp(activity, 44), Ui.WRAP);
            row.addView(actions);
            entries.addView(row);
            Ui.gap(entries, 7);
        }
        if (entries.getChildCount() == 0) entries.addView(Ui.label(activity, "暂无符合条件的文字", 14, Ui.MUTED, false));
    }
}
