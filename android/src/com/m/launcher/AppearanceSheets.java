package com.m.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.List;
import java.util.Locale;

/**
 * Icon pack, icon shape, app-name color, icon color, refresh rate, and underlay wallpaper sheets.
 */
final class AppearanceSheets {
    private AppearanceSheets() {}

    static void showIconPackPicker(SheetsController ctrl, JSONObject cfg, JSONObject themeObj) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        String curPackPkg = themeObj.optString("icon_pack_package", "");
        if ("null".equals(curPackPkg)) curPackPkg = "";

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(ctrl.wrapInMarginFrame(card), false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Icon Pack", "Gói biểu tượng"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(ctrl.sectionLabel(SheetUiKit.tr("Default", "Mặc định"), p));
        boolean isSysDefault = curPackPkg.isEmpty();
        LinearLayout defRow = ctrl.actionRow(
                SheetUiKit.tr("System Default", "Mặc định hệ thống") + (isSysDefault ? "  ✓" : ""),
                SheetUiKit.tr("Use your device's built-in app icons", "Dùng biểu tượng mặc định của máy"),
                p, v -> {
                    try {
                        themeObj.put("icon_pack_package", JSONObject.NULL);
                        cfg.put("theme", themeObj);
                        ctrl.commitConfig(cfg, true);
                    } catch (Throwable ignored) {}
                    dlg.dismiss();
                });
        if (isSysDefault && defRow.getChildCount() > 0 && defRow.getChildAt(0) instanceof TextView) {
            TextView t = (TextView) defRow.getChildAt(0);
            t.setTextColor(p.accentText);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }
        body.addView(defRow);

        // Built-in procedural vector icon pack
        body.addView(ctrl.sectionLabel(SheetUiKit.tr("Built-in", "Tích hợp sẵn"), p));
        boolean isLinearGrad = AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK.equals(curPackPkg);
        LinearLayout lgRow = new LinearLayout(activity);
        lgRow.setOrientation(LinearLayout.HORIZONTAL);
        lgRow.setGravity(Gravity.CENTER_VERTICAL);
        lgRow.setPadding(SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 10), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 10));

        ImageView lgIcon = new ImageView(activity);
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 34), SheetUiKit.dp(activity, 34));
        lglp.rightMargin = SheetUiKit.dp(activity, 12);
        lgIcon.setLayoutParams(lglp);
        lgIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(SheetUiKit.dp(activity, 34)));
        lgRow.addView(lgIcon);

        LinearLayout lgCol = new LinearLayout(activity);
        lgCol.setOrientation(LinearLayout.VERTICAL);
        lgCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView lgTitle = new TextView(activity);
        lgTitle.setText("M Linear Gradient" + (isLinearGrad ? "  ✓" : ""));
        lgTitle.setTextColor(isLinearGrad ? p.accentText : p.text);
        lgTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        if (isLinearGrad) lgTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        lgCol.addView(lgTitle);
        TextView lgSub = new TextView(activity);
        lgSub.setText(SheetUiKit.tr(
                "Minimalist vector outline icons — dynamic colors from original app icons",
                "Biểu tượng vector nét mảnh — tự trích xuất dải màu từ icon gốc của ứng dụng"));
        lgSub.setTextColor(p.sub);
        lgSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lgCol.addView(lgSub);
        lgRow.addView(lgCol);

        lgRow.setOnClickListener(v -> {
            try {
                themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                cfg.put("theme", themeObj);
                ctrl.commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        });
        body.addView(lgRow);

        body.addView(ctrl.sectionLabel(SheetUiKit.tr("Installed Play Store Packs", "Gói đã cài từ CH Play"), p));
        List<AndroidBridge.InstalledIconPack> packs = ctrl.bridge.listInstalledIconPacks();
        if (packs.isEmpty()) {
            body.addView(ctrl.actionRow(
                    SheetUiKit.tr("No Icon Packs installed yet", "Chưa có gói biểu tượng nào được cài"),
                    SheetUiKit.tr("Install any standard Android Icon Pack from Google Play (e.g. Delta, Whicons, LineX, Pixel Icon Pack) then return here to apply it.",
                            "Hãy cài gói biểu tượng chuẩn Android từ CH Play (vd: Delta, Whicons, LineX, Pixel Icon Pack) rồi quay lại đây để áp dụng."),
                    p, null));
        } else {
            for (AndroidBridge.InstalledIconPack pack : packs) {
                boolean selected = pack.packageName.equals(curPackPkg);
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 10), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 10));

                ImageView iv = new ImageView(activity);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 34), SheetUiKit.dp(activity, 34));
                ilp.rightMargin = SheetUiKit.dp(activity, 12);
                iv.setLayoutParams(ilp);
                if (pack.icon != null) iv.setImageDrawable(pack.icon);
                row.addView(iv);

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView tv = new TextView(activity);
                tv.setText(pack.label + (selected ? "  ✓" : ""));
                tv.setTextColor(selected ? p.accentText : p.text);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                if (selected) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                col.addView(tv);
                TextView sv = new TextView(activity);
                sv.setText(pack.packageName);
                sv.setTextColor(p.sub);
                sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                col.addView(sv);
                row.addView(col);

                final String pickedPkg = pack.packageName;
                row.setOnClickListener(v -> {
                    try {
                        themeObj.put("icon_pack_package", pickedPkg);
                        cfg.put("theme", themeObj);
                        ctrl.commitConfig(cfg, true);
                    } catch (Throwable ignored) {}
                    dlg.dismiss();
                });
                body.addView(row);
            }
        }

        card.addView(ctrl.fullHeightScroll(body));

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, SheetUiKit.dp(activity, 12), 0, 0);
        footer.addView(ctrl.pillButton(
                SheetUiKit.tr("Browse Icon Packs on Play Store", "Tìm gói biểu tượng trên CH Play"),
                p.accent, p.accentOn, v -> {
                    dlg.dismiss();
                    ctrl.bridge.openPlayStoreIconPackSearch();
                }));
        card.addView(footer);
        dlg.show();
    }

    private static final class ShapePreviewView extends View {
        private final String shapeName;
        private final int fillColor;
        private final int strokeColor;
        private final float strokeWidthPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShapePreviewView(Context ctx, String shapeName, int fillColor, int strokeColor, float strokeWidthPx) {
            super(ctx);
            this.shapeName = shapeName;
            this.fillColor = fillColor;
            this.strokeColor = strokeColor;
            this.strokeWidthPx = strokeWidthPx;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0f) return;
            Path path = AndroidBridge.buildIconShapePath(shapeName, size);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fillColor);
            canvas.drawPath(path, paint);
            if (strokeColor != 0 && strokeWidthPx > 0f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidthPx);
                paint.setColor(strokeColor);
                canvas.drawPath(path, paint);
            }
        }
    }

    static void showIconShapePicker(SheetsController ctrl, JSONObject cfg, JSONObject themeObj) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        String current = themeObj.optString("icon_shape", "System");
        String[] shapes = new String[] {
                "System", "Circle", "Square", "RoundedSquare", "Squircle", "Teardrop", "Hexagon"
        };
        String[] subs = new String[] {
                SheetUiKit.tr("Keep device's native icon mask", "Giữ nguyên khung biểu tượng gốc của máy"),
                SheetUiKit.tr("Smooth full circle icons", "Biểu tượng hình tròn gọn gàng"),
                SheetUiKit.tr("Crisp flat square edges", "Biểu tượng vuông sắc nét"),
                SheetUiKit.tr("Modern soft rounded corners", "Biểu tượng vuông bo góc hiện đại"),
                SheetUiKit.tr("Continuous superellipse curve", "Đường cong siêu elip mượt mà"),
                SheetUiKit.tr("Rounded top-left/right, subtle corner", "Bo tròn kết hợp góc nhọn tinh tế"),
                SheetUiKit.tr("Geometric 6-sided honeycomb shape", "Biểu tượng lục giác 6 cạnh cá tính")
        };

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(ctrl.wrapInMarginFrame(card), false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Icon Shape", "Hình dạng biểu tượng"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < shapes.length; i++) {
            final String picked = shapes[i];
            boolean selected = picked.equals(current);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 12));

            int previewFill = selected ? p.accentText : p.elevated;
            int previewStroke = selected ? p.accentText : (picked.equals("System") ? p.sub : p.divider);
            float sw = selected ? SheetUiKit.dp(activity, 1.5f) : SheetUiKit.dp(activity, 1.2f);
            ShapePreviewView preview = new ShapePreviewView(activity, picked, previewFill, previewStroke, sw);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 30), SheetUiKit.dp(activity, 30));
            plp.rightMargin = SheetUiKit.dp(activity, 14);
            row.addView(preview, plp);

            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tv = new TextView(activity);
            tv.setText(I18n.optionLabel(picked) + (selected ? "  ✓" : ""));
            tv.setTextColor(selected ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            if (selected) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(tv);
            TextView sv = new TextView(activity);
            sv.setText(subs[i]);
            sv.setTextColor(p.sub);
            sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            col.addView(sv);
            row.addView(col);

            row.setOnClickListener(v -> {
                try {
                    themeObj.put("icon_shape", picked);
                    cfg.put("theme", themeObj);
                    ctrl.commitConfig(cfg, true);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            body.addView(row);
        }
        card.addView(ctrl.fullHeightScroll(body));
        dlg.show();
    }


    static String describeAppNameColor(int argb) {
        if (argb == 0) return SheetUiKit.tr("Auto (Follow theme)", "Tự động (Theo chủ đề)");
        switch (argb) {
            case 0xFFFFFFFF: return SheetUiKit.tr("Pure White", "Trắng tinh");
            case 0xFF111827: return SheetUiKit.tr("Pitch Black", "Đen tuyền");
            case 0xFF38BDF8: return SheetUiKit.tr("Sky Blue", "Xanh bầu trời");
            case 0xFF2DD4BF: return SheetUiKit.tr("Aqua Teal", "Xanh ngọc");
            case 0xFF4ADE80: return SheetUiKit.tr("Mint Green", "Xanh bạc hà");
            case 0xFFFACC15: return SheetUiKit.tr("Sun Yellow", "Vàng nắng");
            case 0xFFFB923C: return SheetUiKit.tr("Coral Orange", "Cam san hô");
            case 0xFFFB7185: return SheetUiKit.tr("Rose Red", "Đỏ hoa hồng");
            case 0xFFF472B6: return SheetUiKit.tr("Sakura Pink", "Hồng phấn");
            case 0xFFC084FC: return SheetUiKit.tr("Lavender", "Tím oải hương");
            default: return String.format(Locale.US, "#%06X", argb & 0x00FFFFFF);
        }
    }

    static void showAppNameColorPicker(SheetsController ctrl, JSONObject cfg, JSONObject themeObj) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        int current = (int) themeObj.optLong("app_name_color", 0L);

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(ctrl.wrapInMarginFrame(card), false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Interface & Text Color", "Màu chữ & Giao diện"), p));

        int[] colors = new int[] {
                0,
                0xFFFFFFFF,
                0xFF111827,
                0xFF38BDF8,
                0xFF2DD4BF,
                0xFF4ADE80,
                0xFFFACC15,
                0xFFFB923C,
                0xFFFB7185,
                0xFFF472B6,
                0xFFC084FC
        };

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);

        for (int col : colors) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 10), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 10));

            View dot = new View(activity);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(col == 0 ? p.text : col);
            dg.setStroke(SheetUiKit.dp(activity, 1.5f), p.divider);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 24), SheetUiKit.dp(activity, 24));
            dlp.rightMargin = SheetUiKit.dp(activity, 14);
            row.addView(dot, dlp);

            TextView tv = new TextView(activity);
            String name = describeAppNameColor(col);
            if (col == current) name = name + "  ✓";
            tv.setText(name);
            tv.setTextColor(col == current ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            row.addView(tv);

            final int picked = col;
            row.setOnClickListener(v -> {
                try {
                    themeObj.put("app_name_color", picked & 0xFFFFFFFFL);
                    cfg.put("theme", themeObj);
                    ctrl.commitConfig(cfg, false);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            list.addView(row);
        }
        scroll.addView(list);
        card.addView(scroll);

        // Custom Hex input row (#RRGGBB)
        card.addView(ctrl.sectionLabel(SheetUiKit.tr("Custom Hex Color", "Mã màu Hex tùy chỉnh"), p));
        LinearLayout hexRow = new LinearLayout(activity);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText hexInput = new EditText(activity);
        hexInput.setHint("#FF6B6B");
        if (current != 0) {
            hexInput.setText(String.format(Locale.US, "#%06X", current & 0x00FFFFFF));
        }
        hexInput.setSingleLine(true);
        hexInput.setTextColor(p.text);
        hexInput.setHintTextColor(p.sub);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(SheetUiKit.dp(activity, 12));
        hexInput.setBackground(inBg);
        hexInput.setPadding(SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 10), SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 10));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.rightMargin = SheetUiKit.dp(activity, 10);
        hexRow.addView(hexInput, hlp);

        hexRow.addView(ctrl.pillButton(SheetUiKit.tr("Apply", "Áp dụng"), p.accent, p.accentOn, v -> {
            String raw = hexInput.getText().toString().trim();
            if (!raw.startsWith("#")) raw = "#" + raw;
            try {
                int parsed = Color.parseColor(raw) | 0xFF000000;
                themeObj.put("app_name_color", parsed & 0xFFFFFFFFL);
                cfg.put("theme", themeObj);
                ctrl.commitConfig(cfg, false);
                dlg.dismiss();
            } catch (Throwable t) {
                Toast.makeText(activity, SheetUiKit.tr("Invalid hex color (use #RRGGBB)", "Mã màu không hợp lệ (dùng dạng #RRGGBB)"), Toast.LENGTH_SHORT).show();
            }
        }));
        card.addView(hexRow);
        dlg.show();
    }

    static String describeRefreshRate(int hz, int hwMaxHz) {
        String sel;
        switch (hz) {
            case 144: sel = SheetUiKit.tr("Up to 144 Hz (Ultra Smooth)", "Lên đến 144 Hz (Siêu mượt)"); break;
            case 120: sel = "120 Hz"; break;
            case 90: sel = "90 Hz"; break;
            case 60: sel = SheetUiKit.tr("60 Hz (Battery Saver)", "60 Hz (Tiết kiệm pin)"); break;
            case 0:
            default: sel = SheetUiKit.tr("System Default", "Tự động theo hệ thống"); break;
        }
        return I18n.isVi()
                ? ("Hiện tại: " + sel + " · Màn hình hỗ trợ tối đa " + hwMaxHz + " Hz")
                : ("Current: " + sel + " · Display max: " + hwMaxHz + " Hz");
    }

    static void showRefreshRatePicker(SheetsController ctrl, JSONObject cfg) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        int current = cfg.optInt("max_refresh_rate_hz", 144);
        int hwMax = ctrl.host.getHardwareMaxRefreshRateHz();
        int[] values = new int[] { 144, 120, 90, 60, 0 };
        String[] labels = new String[] {
                SheetUiKit.tr("Up to 144 Hz (Ultra Smooth)", "Lên đến 144 Hz (Siêu mượt)"),
                "120 Hz",
                "90 Hz",
                SheetUiKit.tr("60 Hz (Battery Saver)", "60 Hz (Tiết kiệm pin)"),
                SheetUiKit.tr("System Default", "Tự động theo hệ thống")
        };

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(ctrl.wrapInMarginFrame(card), false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Display Refresh Rate", "Tần số quét màn hình"), p));
        TextView hint = new TextView(activity);
        hint.setText(I18n.isVi()
                ? ("Tần số quét tối đa phần cứng phát hiện được: " + hwMax + " Hz")
                : ("Detected hardware maximum refresh rate: " + hwMax + " Hz"));
        hint.setTextColor(p.sub);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hint.setPadding(SheetUiKit.dp(activity, 8), 0, SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 8));
        card.addView(hint);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < values.length; i++) {
            final int val = values[i];
            String title = labels[i] + (val == current ? "  ✓" : "");
            body.addView(ctrl.actionRow(title, null, p, v -> {
                try {
                    cfg.put("max_refresh_rate_hz", val);
                    ctrl.commitConfig(cfg, false);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            }));
        }
        card.addView(ctrl.fullHeightScroll(body));
        dlg.show();
    }

    static void showUnderlayWallpaperOptions(SheetsController ctrl) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        SheetUiKit.FloatingCardSheet sheet = ctrl.createFloatingCard(p);
        Dialog dlg = sheet.dialog;
        LinearLayout card = sheet.card;
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Anti-Black Wallpaper", "Ảnh nền chống chớp đen"), p));
        card.addView(ctrl.actionRow(
                SheetUiKit.tr("Pick another wallpaper image", "Chọn ảnh nền khác"),
                SheetUiKit.tr("Opens Photo Picker · No storage permission required",
                        "Mở bộ chọn ảnh hệ thống · Không cần quyền bộ nhớ"),
                p, v -> {
                    dlg.dismiss();
                    ctrl.host.requestPickUnderlayWallpaper();
                }));
        card.addView(ctrl.actionRow(
                SheetUiKit.tr("Turn off & restore system wallpaper", "Tắt & dùng lại hình nền hệ thống"),
                SheetUiKit.tr("Removes cached underlay image", "Xoá lớp ảnh nền đệm của M Launcher"),
                p, v -> {
                    ctrl.bridge.clearUnderlayWallpaper();
                    ctrl.host.onStateMutated(false);
                    Toast.makeText(activity,
                            SheetUiKit.tr("Anti-black wallpaper disabled", "Đã tắt ảnh nền đệm"),
                            Toast.LENGTH_SHORT).show();
                    dlg.dismiss();
                }));
        dlg.show();
    }


    static String describeIconColor(int argb) {
        if (argb == 0) return SheetUiKit.tr("Auto (Original icon colors)", "Tự động (Màu icon gốc)");
        return describeAppNameColor(argb);
    }

    static void showIconColorPicker(SheetsController ctrl, JSONObject cfg, JSONObject themeObj) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        final int current = (int) themeObj.optLong("icon_color", 0L);

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(ctrl.wrapInMarginFrame(card), false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Icon Color", "Màu biểu tượng"), p));

        // Live preview card
        LinearLayout previewCard = new LinearLayout(activity);
        previewCard.setOrientation(LinearLayout.HORIZONTAL);
        previewCard.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setColor(p.elevated);
        prevBg.setCornerRadius(SheetUiKit.dp(activity, 16));
        prevBg.setStroke(SheetUiKit.dp(activity, 1), p.divider);
        previewCard.setBackground(prevBg);
        previewCard.setPadding(SheetUiKit.dp(activity, 16), SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 16), SheetUiKit.dp(activity, 12));

        ImageView previewIcon = new ImageView(activity);
        LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 52), SheetUiKit.dp(activity, 52));
        pilp.rightMargin = SheetUiKit.dp(activity, 16);
        previewIcon.setLayoutParams(pilp);
        previewIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(SheetUiKit.dp(activity, 52), current));
        previewCard.addView(previewIcon);

        LinearLayout prevCol = new LinearLayout(activity);
        prevCol.setOrientation(LinearLayout.VERTICAL);
        TextView prevLabel = new TextView(activity);
        prevLabel.setText(describeIconColor(current));
        prevLabel.setTextColor(p.text);
        prevLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        prevLabel.setTypeface(SheetUiKit.weightTypeface(700));
        prevCol.addView(prevLabel);
        TextView prevSub = new TextView(activity);
        prevSub.setText(SheetUiKit.tr("Applies to M Linear Gradient vector icons", "Áp dụng cho bộ biểu tượng vector M Linear Gradient"));
        prevSub.setTextColor(p.sub);
        prevSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        prevCol.addView(prevSub);
        previewCard.addView(prevCol);
        card.addView(previewCard);

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        // Quick Presets
        body.addView(ctrl.sectionLabel(SheetUiKit.tr("Quick Presets", "Màu nhanh"), p));
        int[] presets = new int[] {
                0,
                0xFFFFFFFF,
                0xFF111827,
                0xFF38BDF8,
                0xFF2DD4BF,
                0xFF4ADE80,
                0xFFFACC15,
                0xFFFB923C,
                0xFFFB7185,
                0xFFC084FC
        };
        for (int col : presets) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 10), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 10));

            View dot = new View(activity);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            if (col == 0) {
                dg.setColors(new int[] { 0xFFFBBF24, 0xFF34D399, 0xFF38BDF8 });
                dg.setOrientation(GradientDrawable.Orientation.TL_BR);
            } else {
                dg.setColor(col);
            }
            dg.setStroke(SheetUiKit.dp(activity, 1.5f), p.divider);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 24), SheetUiKit.dp(activity, 24));
            dlp.rightMargin = SheetUiKit.dp(activity, 14);
            row.addView(dot, dlp);

            TextView tv = new TextView(activity);
            String name = describeIconColor(col);
            if (col == current) name = name + "  ✓";
            tv.setText(name);
            tv.setTextColor(col == current ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            tv.setTypeface(SheetUiKit.weightTypeface(col == current ? 700 : 600));
            row.addView(tv);

            final int picked = col;
            row.setOnClickListener(v -> {
                try {
                    themeObj.put("icon_color", picked & 0xFFFFFFFFL);
                    if (picked != 0) {
                        themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                    }
                    cfg.put("theme", themeObj);
                    ctrl.commitConfig(cfg, true);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            body.addView(row);
        }

        // Color Sliders (Hue / Saturation / Brightness)
        body.addView(ctrl.sectionLabel(SheetUiKit.tr("Color Sliders", "Thanh trượt màu sắc"), p));
        final float[] hsv = new float[3];
        Color.colorToHSV((current != 0 ? current : 0xFF38BDF8) | 0xFF000000, hsv);
        final int[] customColor = new int[] { Color.HSVToColor(hsv) };

        final TextView hueLbl = new TextView(activity);
        hueLbl.setTextColor(p.text);
        hueLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        hueLbl.setTypeface(SheetUiKit.weightTypeface(600));
        hueLbl.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 4));
        body.addView(hueLbl);

        SeekBar hueBar = new SeekBar(activity);
        hueBar.setMax(360);
        hueBar.setProgress(Math.round(hsv[0]));
        GradientDrawable rainbow = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { 0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000 });
        rainbow.setCornerRadius(SheetUiKit.dp(activity, 6));
        hueBar.setBackground(rainbow);
        hueBar.setProgressTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        hueBar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        hueBar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, SheetUiKit.dp(activity, 28));
        hblp.setMargins(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 2), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 8));
        body.addView(hueBar, hblp);

        final TextView satLbl = new TextView(activity);
        satLbl.setTextColor(p.text);
        satLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        satLbl.setTypeface(SheetUiKit.weightTypeface(600));
        satLbl.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 2));
        body.addView(satLbl);

        SeekBar satBar = new SeekBar(activity);
        satBar.setMax(100);
        satBar.setProgress(Math.round(hsv[1] * 100f));
        satBar.setProgressTintList(ColorStateList.valueOf(p.accentText));
        satBar.setThumbTintList(ColorStateList.valueOf(p.accentText));
        body.addView(satBar);

        final TextView valLbl = new TextView(activity);
        valLbl.setTextColor(p.text);
        valLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        valLbl.setTypeface(SheetUiKit.weightTypeface(600));
        valLbl.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 2));
        body.addView(valLbl);

        SeekBar valBar = new SeekBar(activity);
        valBar.setMax(100);
        valBar.setProgress(Math.round(hsv[2] * 100f));
        valBar.setProgressTintList(ColorStateList.valueOf(p.accentText));
        valBar.setThumbTintList(ColorStateList.valueOf(p.accentText));
        body.addView(valBar);

        Runnable syncSliderLabels = () -> {
            hueLbl.setText(SheetUiKit.tr("Hue: ", "Sắc độ: ") + Math.round(hsv[0]) + "°");
            satLbl.setText(SheetUiKit.tr("Saturation: ", "Độ bão hòa: ") + Math.round(hsv[1] * 100f) + "%");
            valLbl.setText(SheetUiKit.tr("Brightness: ", "Độ sáng: ") + Math.round(hsv[2] * 100f) + "%");
        };
        syncSliderLabels.run();

        Runnable updateCustomPreview = () -> {
            customColor[0] = Color.HSVToColor(hsv) | 0xFF000000;
            previewIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(SheetUiKit.dp(activity, 52), customColor[0]));
            prevLabel.setText(String.format(Locale.US, "#%06X", customColor[0] & 0x00FFFFFF));
            syncSliderLabels.run();
        };

        SeekBar.OnSeekBarChangeListener sliderChange = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (seekBar == hueBar) hsv[0] = progress;
                else if (seekBar == satBar) hsv[1] = progress / 100f;
                else if (seekBar == valBar) hsv[2] = progress / 100f;
                updateCustomPreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
        hueBar.setOnSeekBarChangeListener(sliderChange);
        satBar.setOnSeekBarChangeListener(sliderChange);
        valBar.setOnSeekBarChangeListener(sliderChange);

        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, SheetUiKit.dp(activity, 12), 0, 0);
        btns.addView(ctrl.pillButton(SheetUiKit.tr("Apply Color", "Áp dụng màu này"), p.accent, p.accentOn, v -> {
            try {
                themeObj.put("icon_color", customColor[0] & 0xFFFFFFFFL);
                themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                cfg.put("theme", themeObj);
                ctrl.commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        }));
        TextView resetBtn = ctrl.pillButton(SheetUiKit.tr("Original Colors", "Màu icon gốc"), p.elevated, p.text, v -> {
            try {
                themeObj.put("icon_color", 0L);
                cfg.put("theme", themeObj);
                ctrl.commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = SheetUiKit.dp(activity, 10);
        btns.addView(resetBtn, rlp);
        card.addView(btns);
        dlg.show();
    }

}
