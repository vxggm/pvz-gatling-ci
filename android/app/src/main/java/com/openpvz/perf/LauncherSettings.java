package com.openpvz.perf;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.util.AtomicFile;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

final class LauncherSettings {
    static void show(Activity activity) {
        File folder = AndroidSaveFiles.directory(activity);
        File path = new File(folder, "settings.json");
        AtomicFile output = new AtomicFile(path);
        JSONObject settings;
        try {
            settings = read(activity, folder, output);
        } catch (IOException | JSONException error) {
            Toast.makeText(activity, "无法读取 settings.json：" + error.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        fields.setPadding(inset, 0, inset, 0);
        CheckBox auto = toggle(fields, "自动检测屏幕刷新率", settings.optBoolean("autoDetectFrameRate", true));
        EditText fps = number(fields, "目标帧率", settings.optInt("targetFps", 100));
        fps.setEnabled(!auto.isChecked());
        auto.setOnCheckedChangeListener((button, checked) -> fps.setEnabled(!checked));
        EditText music = number(fields, "音乐音量（0–100）", settings.optInt("musicVolume", 85));
        EditText sfx = number(fields, "音效音量（0–100）", settings.optInt("sfxVolume", 100));
        CheckBox muted = toggle(fields, "静音", settings.optInt("muted", 0) > 0);
        CheckBox landscape = toggle(fields, "使用横板 UI", settings.optBoolean("landscapeUI", false));
        CheckBox unlock = toggle(fields, "全解锁", settings.optBoolean("unlockAllLevels", false));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("游戏设置")
                .setView(scroll).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                settings.put("autoDetectFrameRate", auto.isChecked());
                if (!auto.isChecked()) settings.put("targetFps", validate(fps, 30, 1000000000));
                settings.put("musicVolume", validate(music, 0, 100));
                settings.put("sfxVolume", validate(sfx, 0, 100));
                settings.put("muted", muted.isChecked() ? 1 : 0);
                settings.put("landscapeUI", landscape.isChecked());
                settings.put("unlockAllLevels", unlock.isChecked());
                FileOutputStream file = output.startWrite();
                try {
                    file.write((settings.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
                    output.finishWrite(file);
                } catch (IOException | JSONException error) {
                    output.failWrite(file);
                    throw error;
                }
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                Toast.makeText(activity, error.getMessage(), Toast.LENGTH_LONG).show();
            } catch (IOException | JSONException error) {
                Toast.makeText(activity, "无法保存 settings.json：" + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        }));
        dialog.show();
    }

    private static JSONObject read(Activity activity, File folder, AtomicFile primary)
            throws IOException, JSONException {
        if (primary.getBaseFile().exists() || new File(primary.getBaseFile() + ".bak").exists())
            return read(primary);
        if (!new File(folder, ".user-data-migrated").exists()) {
            for (File legacy : new File[]{activity.getExternalFilesDir(null), activity.getFilesDir()}) {
                if (legacy == null || legacy.equals(folder)) continue;
                File candidate = new File(legacy, "settings.json");
                if (candidate.isFile()) return read(new AtomicFile(candidate));
            }
        }
        return new JSONObject();
    }

    private static JSONObject read(AtomicFile file) throws IOException, JSONException {
        return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
    }

    private static CheckBox toggle(LinearLayout fields, String label, boolean checked) {
        CheckBox control = new CheckBox(fields.getContext());
        control.setText(label);
        control.setChecked(checked);
        fields.addView(control);
        return control;
    }

    private static EditText number(LinearLayout fields, String label, int value) {
        EditText input = new EditText(fields.getContext());
        android.widget.TextView title = new android.widget.TextView(fields.getContext());
        title.setText(label);
        fields.addView(title);
        input.setContentDescription(label);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setText(Integer.toString(value));
        fields.addView(input);
        return input;
    }

    private static int validate(EditText field, int minimum, int maximum) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            if (value >= minimum && value <= maximum) return value;
        } catch (NumberFormatException ignored) {}
        field.requestFocus();
        throw new IllegalArgumentException(field.getContentDescription() + "应为 " + minimum + "–" + maximum + " 的整数");
    }
}
