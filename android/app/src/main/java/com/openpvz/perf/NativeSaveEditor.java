package com.openpvz.perf;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Visible Android controls. The save engine handles format checks and commits. */
final class NativeSaveEditor {
    private static final String[] SCENES = {"白天","黑夜","泳池","浓雾","屋顶","月夜"};
    private static final String[] LAYERS = {"植物","底座","南瓜","咖啡豆","梯子"};
    private static final String[] PLANTS = ("豌豆射手 向日葵 樱桃炸弹 坚果 土豆雷 寒冰射手 大嘴花 双发射手 "
            + "小喷菇 阳光菇 大喷菇 墓碑吞噬者 魅惑菇 胆小菇 寒冰菇 毁灭菇 睡莲 窝瓜 三线射手 缠绕海草 火爆辣椒 地刺 火炬树桩 高坚果 "
            + "水兵菇 路灯花 仙人掌 三叶草 裂荚射手 杨桃 南瓜头 磁力菇 卷心菜投手 花盆 玉米投手 咖啡豆 大蒜 叶子保护伞 金盏花 西瓜投手 "
            + "机枪射手 双子向日葵 忧郁菇 香蒲 冰西瓜 吸金磁 地刺王 玉米加农炮").split(" ");
    private static final String[] SHOP = ("机枪射手 双子向日葵 忧郁菇 香蒲 冰西瓜 吸金磁 地刺王 玉米加农炮 模仿者 额外小推车 "
            + "金盏花1 金盏花2 金盏花3 金浇水壶 肥料 杀虫剂 留声机 园艺手套 蘑菇园 手推车 蜗牛 额外卡槽次数 "
            + "泳池清理车 屋顶清理车 钉耙次数 水族馆 巧克力 智慧树 树肥 坚果包扎术").split(" ");
    private static final String[] ACHIEVEMENTS = ("庭院守卫 诺贝尔豌豆奖 死而无憾 瓷器店 土豆雷爆破 爆破专家 植物收集家 不许用豌豆 "
            + "滚动的脑袋 禁止空运 僵尸学家 小气鬼 阳光灿烂 爆米花派对 早安 无菇之夜 超越坟墓 不朽 智慧高耸 胡子模式").split(" ");
    private final SaveEditorActivity activity;
    private final LinearLayout root;
    private final LinearLayout content;
    private final ScrollView scroll;
    private final TextView status;
    private final RadioGroup tabs;
    private final int[] tabIds = new int[4];
    private final List<Button> actions = new ArrayList<>();
    private final ArrayDeque<int[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private JSONArray profiles = new JSONArray(), saves = new JSONArray(), modes = new JSONArray(), presets = new JSONArray();
    private int page, profileIndex, saveIndex, scene = 2, layer, plant;
    private int[] cells = new int[54];
    private int rake, flags = 128, seed = 114514, sun = 9990;
    private boolean busy = true, erase, imitate, awake = true;
    private String destination = "game1_58.dat64", pendingImport = "";
    private EditText lineupCode, rakeField, flagsField, seedField, sunField, destinationField;
    private final Button[] tiles = new Button[54];

    NativeSaveEditor(SaveEditorActivity activity) {
        this.activity = activity;
        root = column();
        root.setFitsSystemWindows(true);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.setBackgroundColor(0xff101923);
        LinearLayout header = new LinearLayout(activity);
        TextView title = label("自定义存档");
        title.setTextSize(22);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("返回", activity::finish, false));
        root.addView(header);
        tabs = new RadioGroup(activity);
        tabs.setOrientation(RadioGroup.HORIZONTAL);
        String[] names = {"用户进度","布阵","DAT64","文件名"};
        for (int i = 0; i < names.length; i++) {
            RadioButton tab = new RadioButton(activity);
            tabIds[i] = View.generateViewId();
            tab.setId(tabIds[i]);
            tab.setText(names[i]);
            tab.setTextSize(14);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine();
            tab.setButtonDrawable(null);
            tab.setPadding(dp(4), 0, dp(4), 0);
            int[][] states = {
                    {android.R.attr.state_checked}, {android.R.attr.state_pressed}, {}
            };
            tab.setTextColor(new ColorStateList(states, new int[]{0xff101923, 0xffe6edf5, 0xffc9d6e4}));
            StateListDrawable background = new StateListDrawable();
            background.addState(states[0], tabBackground(0xffa6debb));
            background.addState(states[1], tabBackground(0xff344d60));
            background.addState(states[2], tabBackground(0xff243448));
            tab.setBackground(background);
            RadioGroup.LayoutParams item = new RadioGroup.LayoutParams(0, dp(46), 1);
            if (i > 0) item.setMarginStart(dp(4));
            tabs.addView(tab, item);
        }
        tabs.check(tabIds[page]);
        tabs.setOnCheckedChangeListener((group, checkedId) -> {
            for (int i = 0; i < tabIds.length; i++) {
                if (tabIds[i] != checkedId || page == i) continue;
                if (page == 1) rememberRecipe();
                page = i;
                draw();
                return;
            }
        });
        root.addView(tabs);
        status = label("正在读取存档…");
        status.setTextColor(0xffa6debb);
        root.addView(status);
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        content = column();
        content.setPadding(0, dp(8), 0, dp(8));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        draw();
    }

    View view() { return root; }

    void setBusy(boolean active, String message) {
        busy = active;
        status.setText(message);
        status.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
        for (Button action : actions) action.setEnabled(!busy);
    }

    void receive(String operation, JSONObject data) {
        if (data == null) {
            if (operation.equals("import")) confirm("导入 " + pendingImport + "？已有同名存档会被替换。",
                    () -> send("import", json("name", pendingImport, "confirm", true)));
            return;
        }
        if (data.has("profiles")) {
            int selected = data.optInt("id", profile().optInt("id"));
            profiles = data.optJSONArray("profiles");
            profileIndex = 0;
            for (int i = 0; i < profiles.length(); i++)
                if (profiles.optJSONObject(i).optInt("id") == selected) profileIndex = i;
        }
        if (data.has("saves")) {
            String selected = save();
            saves = data.optJSONArray("saves");
            saveIndex = 0;
            for (int i = 0; i < saves.length(); i++) if (saves.optString(i).equals(selected)) saveIndex = i;
        }
        if (data.has("modes")) modes = data.optJSONArray("modes");
        if (data.has("presets")) presets = data.optJSONArray("presets");
        JSONObject board = data.optJSONObject("metadata");
        if (board == null) board = data.optJSONObject("lineup");
        if (board != null) {
            JSONArray values = board.optJSONArray("cells");
            if (values != null) {
                undo.clear();
                redo.clear();
                cells = new int[54];
                for (int i = 0; i < cells.length; i++) cells[i] = values.optInt(i);
            }
            scene = board.optInt("scene", scene);
            rake = board.optInt("rake");
            flags = board.optInt("flags", flags);
            seed = board.optInt("seed", seed);
            sun = board.optInt("sun", sun);
            if (operation.equals("extract")) {
                destination = save();
                page = 1;
            }
        }
        if (board != null || data.has("profiles") || data.has("presets") || data.has("saves")) draw();
        if (data.has("code") && page == 1 && lineupCode != null) lineupCode.setText(data.optString("code"));
        if (data.has("message")) setBusy(false, data.optString("message"));
        else if (operation.equals("generate")) setBusy(false, "已生成 " + destination);
        else if (operation.equals("import")) setBusy(false, "已导入 " + pendingImport);
        else if (operation.equals("edit-user")) setBusy(false, "已保存用户进度。");
    }

    private void draw() {
        if (tabs.getCheckedRadioButtonId() != tabIds[page]) tabs.check(tabIds[page]);
        actions.clear();
        content.removeAllViews();
        if (page == 0) drawProfiles();
        else if (page == 1) drawLineup();
        else if (page == 2) drawFiles();
        else drawGuide();
        scroll.scrollTo(0, 0);
    }

    private GradientDrawable tabBackground(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(8));
        return background;
    }

    private JSONObject profile() {
        JSONObject row = profiles.optJSONObject(profileIndex);
        return row == null ? new JSONObject() : row;
    }

    private String save() { return saves.optString(saveIndex); }

    private void drawProfiles() {
        if (profiles.length() > 0) action("选择用户 · " + profile().optString("name"), () -> {
            String[] names = new String[profiles.length()];
            for (int i = 0; i < names.length; i++) {
                JSONObject row = profiles.optJSONObject(i);
                names[i] = row.optString("name") + " · ID " + row.optInt("id");
            }
            options("选择用户", names, index -> { profileIndex = index; draw(); });
        });
        action("新增用户", () -> send("add-user", json("perfect", false)));
        action("新增完美存档用户", () -> send("add-user", json("perfect", true)));
        if (profiles.length() == 0) return;
        action("分享全部用户资料", () -> send("export-users", json()));
        JSONObject row = profile();
        JSONObject progress = row.optJSONObject("progress");
        int oldId = row.optInt("id");
        EditText id = field(content, "用户 ID", oldId, true);
        EditText name = field(content, "用户名（ASCII）", row.optString("name"), false);
        EditText level = field(content, "冒险关卡（1–50）", progress.optInt("level"), true);
        EditText coins = field(content, "金币（10 的倍数）", progress.optInt("coins"), true);
        EditText finished = field(content, "冒险通关次数", progress.optInt("finished"), true);
        JSONArray records = cloneArray(progress.optJSONArray("records"));
        JSONArray purchases = cloneArray(progress.optJSONArray("purchases"));
        JSONArray achievements = cloneArray(progress.optJSONArray("achievements"));
        JSONArray unlocks = progress.optJSONArray("unlocks");
        CheckBox mini = check(content, "解锁小游戏", unlocks.optBoolean(0));
        CheckBox puzzle = check(content, "解锁解谜", unlocks.optBoolean(1));
        CheckBox survival = check(content, "解锁生存", unlocks.optBoolean(2));
        action("小游戏、解谜、生存记录", () -> {
            List<String> labels = new ArrayList<>();
            List<Integer> ids = new ArrayList<>();
            for (int i = 0; i < modes.length(); i++) {
                JSONObject mode = modes.optJSONObject(i);
                int key = mode.optInt("id");
                if (key < 1 || key > 71 || key == 34 || key == 35) continue;
                labels.add(key == 71 ? "智慧树高度" : mode.optString("name"));
                ids.add(key);
            }
            options("选择记录", labels.toArray(new String[0]), i ->
                    editNumber(labels.get(i), records.optInt(ids.get(i)), value -> set(records, ids.get(i), value)));
        });
        action("商店购买与道具", () -> options("选择道具", SHOP, i -> {
            int current = purchases.optInt(i);
            boolean inventory = i == 14 || i == 15 || i == 26 || i == 28;
            editNumber(SHOP[i], inventory ? Math.max(0, current - 1000) : current, value -> {
                if (inventory && value != Math.max(0, current - 1000) && value != 0)
                    value = Math.addExact(value, 1000);
                set(purchases, i, value);
            });
        }));
        action("成就", () -> {
            boolean[] selected = new boolean[ACHIEVEMENTS.length];
            for (int i = 0; i < selected.length; i++) selected[i] = achievements.optBoolean(i);
            new AlertDialog.Builder(activity).setTitle("成就")
                    .setMultiChoiceItems(ACHIEVEMENTS, selected, (dialog, i, checked) -> selected[i] = checked)
                    .setNegativeButton("取消", null).setPositiveButton("确定", (dialog, which) -> {
                        for (int i = 0; i < selected.length; i++) set(achievements, i, selected[i]);
                    }).show();
        });
        action("保存用户进度", () -> {
            JSONObject patch = json("level", integer(level), "coins", integer(coins), "finished", integer(finished),
                    "unlocks", new JSONArray().put(mini.isChecked()).put(puzzle.isChecked()).put(survival.isChecked()),
                    "records", records, "purchases", purchases, "achievements", achievements);
            int updatedId = integer(id);
            Runnable store = () -> send("edit-user", json("oldId", oldId, "id", updatedId, "name", text(name), "patch", patch));
            if (updatedId == oldId) store.run();
            else confirm("修改用户 ID 后，所属关卡文件将一并改名。", store);
        });
        action("删除用户及所属关卡", () -> confirm("删除 " + row.optString("name") + " 的用户资料和所有关卡存档？",
                () -> send("delete-user", json("id", oldId))));
    }

    private void drawFiles() {
        if (saves.length() > 0) {
            action("选择关卡 · " + save(), () -> options("选择关卡", strings(saves), i -> { saveIndex = i; draw(); }));
            action("分享关卡 DAT64", () -> send("export", json("name", save())));
            action("提取当前布阵", () -> send("extract", json("name", save())));
            action("修复植物攻击卡死并分享副本", () -> send("repair-plant-attacks", json("name", save())));
        } else content.addView(label("暂无关卡存档。"));
        action("导入用户或关卡 DAT64", () -> activity.selectImport(false));
    }

    void importReady(boolean lineup, String filename) {
        if (lineup) {
            confirm("用所选文件替换阵型库？当前布阵和 DAT64 会保留。", () -> send("import-lineups", json()));
            return;
        }
        String candidate = filename != null && filename.matches("(?:game[1-9]\\d*_\\d+|user[1-9]\\d*)\\.dat64")
                ? filename : save().isEmpty() ? destination : save();
        ask("目标 DAT64 文件名", candidate, false, name -> {
            pendingImport = name;
            send("import", json("name", name));
        });
    }

    private void drawGuide() {
        for (int i = 0; i < modes.length(); i++) {
            JSONObject mode = modes.optJSONObject(i);
            if (mode.optBoolean("checkpoint"))
                content.addView(label(mode.optString("name") + "  ·  game<用户ID>_" + mode.optInt("id") + ".dat64"));
        }
    }

    private void drawLineup() {
        action("场景 · " + SCENES[scene], () -> options("选择场景", SCENES, index -> {
            rememberRecipe();
            if (index != scene) confirm("切换场景会清空当前画板。", () -> {
                scene = index;
                rake = 0;
                cells = new int[54];
                undo.clear();
                redo.clear();
                draw();
            });
        }));
        action("图层 · " + LAYERS[layer], () -> options("选择画笔图层", LAYERS, index -> {
            rememberRecipe();
            layer = index;
            plant = layer == 1 ? 1 : 0;
            draw();
        }));
        if (layer < 2) action("画笔 · " + (layer == 0 ? PLANTS[plant] : baseName(plant)), () -> {
            String[] names = layer == 0 ? PLANTS : new String[]{"睡莲","花盆","墓碑"};
            options("选择画笔", names, index -> {
                if (layer == 0 && (index == 16 || index == 30 || index == 33 || index == 35)) {
                    setBusy(false, "请在对应的底座、南瓜或咖啡豆图层绘制。");
                    return;
                }
                rememberRecipe();
                plant = layer == 0 ? index : index + 1;
                draw();
            });
        });
        check(content, "擦除所选图层", erase).setOnCheckedChangeListener((v, value) -> erase = value);
        check(content, "模仿者", imitate).setOnCheckedChangeListener((v, value) -> imitate = value);
        check(content, "植物已唤醒", awake).setOnCheckedChangeListener((v, value) -> awake = value);
        for (int row = 0; row < (scene == 2 || scene == 3 ? 6 : 5); row++) {
            LinearLayout line = new LinearLayout(activity);
            content.addView(line);
            for (int col = 0; col < 9; col++) {
                final int index = row * 9 + col;
                Button tile = button("", () -> paint(index, erase), true);
                tile.setMinWidth(0);
                tile.setMinimumWidth(0);
                tile.setPadding(0, 0, 0, 0);
                tile.setTextSize(11);
                tile.setOnLongClickListener(v -> { paint(index, true); return true; });
                tiles[index] = tile;
                line.addView(tile, new LinearLayout.LayoutParams(0, dp(51), 1));
                tileLabel(index);
            }
        }
        LinearLayout history = new LinearLayout(activity);
        history.addView(button("撤销", () -> restore(undo, redo), true), new LinearLayout.LayoutParams(0,-2,1));
        history.addView(button("重做", () -> restore(redo, undo), true), new LinearLayout.LayoutParams(0,-2,1));
        content.addView(history);
        lineupCode = field(content, "阵型码", "", false);
        action("读取阵型码", () -> send("decode-lineup", json("code", text(lineupCode))));
        action("生成阵型码", () -> send("encode-lineup", json("recipe", recipe())));
        action("阵型库", () -> {
            String[] names = new String[presets.length()];
            for (int i = 0; i < names.length; i++) names[i] = presets.optJSONObject(i).optString("name");
            options("选择阵型", names, index -> {
                String code = presets.optJSONObject(index).optString("code");
                options(names[index], new String[]{"载入","从阵型库删除"}, choice -> {
                    if (choice == 0) send("decode-lineup", json("code", code));
                    else confirm("从阵型库删除这个阵型？", () -> send("delete-lineup", json("code", code)));
                });
            });
        });
        action("保存到阵型库", () -> ask("阵型名称", "我的阵型", false,
                name -> send("save-lineup", json("name", name, "recipe", recipe()))));
        action("分享阵型库", () -> send("export-lineups", json()));
        action("导入阵型库", () -> activity.selectImport(true));
        rakeField = field(content, "钉耙行（0 表示无）", rake, true);
        flagsField = field(content, "旗数", flags, true);
        seedField = field(content, "随机种子", seed, true);
        sunField = field(content, "阳光", sun, true);
        destinationField = field(content, "目标关卡文件名", destination, false);
        action("分享关卡配方", () -> send("export-recipe", json("recipe", recipe())));
        action("生成并写入 DAT64", () -> {
            JSONObject draft = recipe();
            String name = destination;
            confirm("写入 " + name + "？已有同名关卡会被替换。", () -> send("generate", json("name", name, "recipe", draft)));
        });
    }

    private void rememberRecipe() {
        if (rakeField == null) return;
        rake = parsedOr(rakeField, rake);
        flags = parsedOr(flagsField, flags);
        seed = parsedOr(seedField, seed);
        sun = parsedOr(sunField, sun);
        destination = text(destinationField);
    }

    private JSONObject recipe() {
        rake = integer(rakeField);
        flags = integer(flagsField);
        seed = integer(seedField);
        sun = integer(sunField);
        destination = text(destinationField);
        JSONArray packed = new JSONArray();
        int count = scene == 2 || scene == 3 ? 54 : 45;
        for (int i = 0; i < count; i++) packed.put(cells[i]);
        return json("scene", scene, "rake", rake, "cells", packed, "flags", flags, "seed", seed, "sun", sun);
    }

    private void paint(int index, boolean remove) {
        if (busy) return;
        int old = cells[index], im = imitate ? 1 : 0, value;
        switch (layer) {
            case 0: value = (old & 255) | (remove ? 0 : ((plant + 1) << 10) | (im << 9) | (awake ? 256 : 0)); break;
            case 1: value = (old & ~224) | (remove ? 0 : (plant << 6) | (plant == 3 ? 0 : im << 5)); break;
            case 2: value = (old & ~24) | (remove ? 0 : 16 | (im << 3)); break;
            case 3: value = (old & ~6) | (remove ? 0 : 4 | (im << 1)); break;
            default: value = (old & ~1) | (remove ? 0 : 1); break;
        }
        if (old == value) return;
        if (undo.size() == 100) undo.removeFirst();
        undo.addLast(cells.clone());
        redo.clear();
        cells[index] = value;
        tileLabel(index);
    }

    private void restore(ArrayDeque<int[]> from, ArrayDeque<int[]> to) {
        if (from.isEmpty()) return;
        to.addLast(cells);
        cells = from.removeLast();
        for (int i = 0; i < (scene == 2 || scene == 3 ? 54 : 45); i++) tileLabel(i);
    }

    private void tileLabel(int index) {
        int value = cells[index], type = (value >>> 10) - 1;
        String plantName = type >= 0 && type < PLANTS.length ? PLANTS[type] : "";
        String overlays = baseName((value >>> 6) & 3)
                + ((value & 16) != 0 ? " 南瓜" : "") + ((value & 4) != 0 ? " 咖啡" : "")
                + ((value & 1) != 0 ? " 梯" : "") + ((value & 512) != 0 ? " 仿" : "");
        String full = (plantName + " " + overlays).trim();
        tiles[index].setText(full.isEmpty() ? "·" : (plantName.isEmpty() ? overlays.trim() : plantName));
        tiles[index].setContentDescription((index / 9 + 1) + "行" + (index % 9 + 1) + "列 " + full);
    }

    private String baseName(int base) {
        return base == 1 ? "睡莲" : base == 2 ? "花盆" : base == 3 ? "墓碑" : "";
    }

    private void confirm(String message, Runnable accept) {
        new AlertDialog.Builder(activity).setTitle("确认操作").setMessage(message)
                .setNegativeButton("取消", null).setPositiveButton("确认", (d, w) -> checked(accept)).show();
    }

    private void options(String title, String[] values, Pick accept) {
        new AlertDialog.Builder(activity).setTitle(title).setItems(values, (d, which) -> checked(() -> accept.choose(which)))
                .setNegativeButton("取消", null).show();
    }

    private void ask(String title, String initial, boolean numeric, Answer answer) {
        LinearLayout fields = column();
        fields.setPadding(dp(20), 0, dp(20), 0);
        EditText input = field(fields, title, initial, numeric);
        new AlertDialog.Builder(activity).setTitle(title).setView(fields).setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> checked(() -> answer.accept(text(input)))).show();
    }

    private void editNumber(String label, int initial, Pick update) {
        ask(label, String.valueOf(initial), true, value -> update.choose(Integer.parseInt(value)));
    }

    private void checked(Runnable run) {
        try { run.run(); } catch (RuntimeException e) {
            setBusy(false, e instanceof NumberFormatException ? "请输入有效整数。" : e.getMessage());
        }
    }

    private void send(String op, JSONObject value) { activity.request(op, value); }
    private void action(String title, Runnable run) { content.addView(button(title, run, true)); }

    private Button button(String title, Runnable run, boolean toggle) {
        Button view = new Button(activity);
        view.setText(title);
        view.setAllCaps(false);
        view.setEnabled(!toggle || !busy);
        view.setOnClickListener(v -> checked(run));
        if (toggle) actions.add(view);
        return view;
    }

    private EditText field(LinearLayout parent, String caption, Object initial, boolean numeric) {
        TextView title = label(caption);
        EditText input = new EditText(activity);
        boolean dark = parent == content;
        if (dark) input.setTextColor(0xffe6edf5);
        else title.setTextColor(0xff182026);
        parent.addView(title);
        input.setContentDescription(caption);
        input.setSingleLine(true);
        input.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        input.setText(String.valueOf(initial));
        parent.addView(input);
        return input;
    }

    private CheckBox check(LinearLayout parent, String title, boolean value) {
        CheckBox box = new CheckBox(activity);
        box.setText(title);
        box.setTextColor(0xffe6edf5);
        box.setChecked(value);
        parent.addView(box);
        return box;
    }

    private TextView label(String value) {
        TextView title = new TextView(activity);
        title.setText(value);
        title.setTextColor(0xffe6edf5);
        title.setTextSize(16);
        return title;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
    private static String text(EditText field) { return field.getText().toString().trim(); }
    private static int integer(EditText field) { return Integer.parseInt(text(field)); }
    private static int parsedOr(EditText field, int fallback) {
        try { return integer(field); } catch (NumberFormatException ignored) { return fallback; }
    }
    private static String[] strings(JSONArray array) {
        String[] values = new String[array.length()];
        for (int i = 0; i < values.length; i++) values[i] = array.optString(i);
        return values;
    }

    private static JSONArray cloneArray(JSONArray source) {
        JSONArray copy = new JSONArray();
        for (int i = 0; i < source.length(); i++) copy.put(source.opt(i));
        return copy;
    }

    private static void set(JSONArray array, int i, Object value) {
        try { array.put(i, value); } catch (JSONException error) { throw new IllegalArgumentException(error); }
    }

    private static JSONObject json(Object... pairs) {
        JSONObject result = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException error) { throw new IllegalArgumentException(error); }
        return result;
    }

    private interface Pick { void choose(int index); }
    private interface Answer { void accept(String value); }
}
