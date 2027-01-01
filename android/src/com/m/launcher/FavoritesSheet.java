package com.m.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Favorites picker & GPU-only drag-and-drop reorder sheet (no bringToFront during drag).
 */
final class FavoritesSheet {
    private FavoritesSheet() {}

    static void showEditFavoritesSheet(SheetsController ctrl) {
        final Activity activity = ctrl.activity;
        SheetUiKit.Pal p = SheetUiKit.palette();
        JSONObject initCfg = ctrl.readConfig();
        Set<String> initFavs = new HashSet<>();
        JSONArray initArr = initCfg.optJSONArray("favorites");
        if (initArr != null) {
            for (int i = 0; i < initArr.length(); i++) initFavs.add(initArr.optString(i));
        }

        final java.util.Map<String, AndroidBridge.LoadedApp> appByPkg = new java.util.HashMap<>();
        for (AndroidBridge.LoadedApp app : ctrl.bridge.cachedApps) {
            appByPkg.put(app.packageName, app);
        }
        final java.util.Map<String, CheckBox> checkBoxByPkg = new java.util.HashMap<>();
        final boolean[] suppressCheck = new boolean[]{false};

        LinearLayout card = ctrl.cardContainer(p);
        Dialog dlg = ctrl.buildSheetDialog(card, false);
        card.addView(ctrl.headerTitle(SheetUiKit.tr("Your Favorites", "Ứng dụng Yêu thích"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, SheetUiKit.dp(activity, 8));
        final ScrollView scroll = ctrl.compactSheetScroll(body, 110);
        card.addView(scroll);

        // --- SECTION 1: PINNED FAVORITES (DRAG ≡ OR TAP ↑ ↓) ---
        TextView pinnedHeader = ctrl.sectionLabel(SheetUiKit.tr("Pinned Favorites", "Đã ghim"), p);
        pinnedHeader.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 2));
        body.addView(pinnedHeader);

        TextView pinnedHint = new TextView(activity);
        pinnedHint.setText(SheetUiKit.tr("Drag ≡ or tap ↑ ↓ to reorder on Home", "Kéo ≡ hoặc bấm ↑ ↓ để sắp xếp thứ tự hiển thị"));
        pinnedHint.setTextColor(p.sub);
        pinnedHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        pinnedHint.setPadding(SheetUiKit.dp(activity, 8), 0, SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 8));
        body.addView(pinnedHint);

        final LinearLayout pinnedContainer = new LinearLayout(activity);
        pinnedContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(pinnedContainer);

        final Runnable[] rebuildRef = new Runnable[1];
        final Runnable[] rebuildImmediateRef = new Runnable[1];
        final java.util.function.Consumer<Boolean> rebuildPinned = animate -> {
            if (animate) {
                try {
                    ChangeBounds cb = new ChangeBounds();
                    cb.setDuration(140);
                    cb.setInterpolator(SheetUiKit.ENTER_INTERP);
                    TransitionManager.beginDelayedTransition(pinnedContainer, cb);
                } catch (Throwable ignored) {}
            }
            pinnedContainer.removeAllViews();

            JSONObject cfg = ctrl.readConfig();
            JSONArray fa = cfg.optJSONArray("favorites");
            final List<String> pinnedPkgs = new ArrayList<>();
            final List<Integer> rawIndices = new ArrayList<>();
            if (fa != null) {
                for (int i = 0; i < fa.length(); i++) {
                    String pkg = fa.optString(i);
                    if (appByPkg.containsKey(pkg)) {
                        pinnedPkgs.add(pkg);
                        rawIndices.add(i);
                    }
                }
            }

            if (pinnedPkgs.isEmpty()) {
                TextView empty = new TextView(activity);
                empty.setText(SheetUiKit.tr("No favorites pinned yet. Pick apps below.", "Chưa ghim ứng dụng nào. Hãy chọn ở danh sách bên dưới."));
                empty.setTextColor(p.sub);
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                empty.setPadding(SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 12), SheetUiKit.dp(activity, 12));
                GradientDrawable ebg = new GradientDrawable();
                ebg.setColor(p.elevated);
                ebg.setCornerRadius(SheetUiKit.dp(activity, 14));
                empty.setBackground(ebg);
                pinnedContainer.addView(empty);
                return;
            }

            final int count = pinnedPkgs.size();
            for (int i = 0; i < count; i++) {
                final int idx = i;
                final String pkg = pinnedPkgs.get(i);
                final AndroidBridge.LoadedApp app = appByPkg.get(pkg);

                final LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 4), SheetUiKit.dp(activity, 4), SheetUiKit.dp(activity, 4));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = SheetUiKit.dp(activity, 3);
                rlp.bottomMargin = SheetUiKit.dp(activity, 3);
                row.setLayoutParams(rlp);

                row.setBackground(SheetUiKit.makeInnerCardBg(activity, p, 14f));

                // Drag handle (≡)
                TextView handle = new TextView(activity);
                handle.setText("≡");
                handle.setTextColor(p.sub);
                handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
                handle.setGravity(Gravity.CENTER);
                handle.setLayoutParams(new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 36), SheetUiKit.dp(activity, 36)));
                handle.setOnTouchListener(new View.OnTouchListener() {
                    int startIdx = -1;
                    int curIdx = -1;
                    float startRawY = 0f;
                    float stepH = 1f;

                    @Override
                    public boolean onTouch(View hv, MotionEvent ev) {
                        int act = ev.getActionMasked();
                        if (act == MotionEvent.ACTION_DOWN) {
                            scroll.requestDisallowInterceptTouchEvent(true);
                            startIdx = pinnedContainer.indexOfChild(row);
                            curIdx = startIdx;
                            startRawY = ev.getRawY();
                            stepH = Math.max(1f, row.getHeight() + SheetUiKit.dp(activity, 8));
                            GradientDrawable dragBg = new GradientDrawable();
                            dragBg.setColor(SheetUiKit.elevatedSurfaceColor(p.elevated));
                            dragBg.setCornerRadius(SheetUiKit.dp(activity, 14));
                            dragBg.setStroke(SheetUiKit.dp(activity, 1), SheetUiKit.switchCheckedColor(p));
                            row.setBackground(dragBg);
                            row.setTranslationZ(SheetUiKit.dp(activity, 8));
                            row.setElevation(SheetUiKit.dp(activity, 8));
                            row.animate().scaleX(1.02f).scaleY(1.02f).alpha(0.95f).setDuration(90).start();
                            return true;
                        } else if (act == MotionEvent.ACTION_MOVE) {
                            if (startIdx < 0) return false;
                            float dy = ev.getRawY() - startRawY;
                            row.setTranslationY(dy);

                            int curCount = pinnedContainer.getChildCount();
                            int targetIdx = startIdx + Math.round(dy / stepH);
                            if (targetIdx < 0) targetIdx = 0;
                            if (targetIdx >= curCount) targetIdx = curCount - 1;

                            if (targetIdx != curIdx) {
                                curIdx = targetIdx;
                                hv.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                                for (int k = 0; k < curCount; k++) {
                                    if (k == startIdx) continue;
                                    View sib = pinnedContainer.getChildAt(k);
                                    float shift = 0f;
                                    if (startIdx < curIdx && k > startIdx && k <= curIdx) {
                                        shift = -stepH;
                                    } else if (curIdx < startIdx && k >= curIdx && k < startIdx) {
                                        shift = stepH;
                                    }
                                    sib.animate().translationY(shift).setDuration(110).setInterpolator(SheetUiKit.ENTER_INTERP).start();
                                }
                            }
                            return true;
                        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                            scroll.requestDisallowInterceptTouchEvent(false);
                            row.setBackground(SheetUiKit.makeInnerCardBg(activity, p, 14f));
                            row.setTranslationZ(0f);
                            row.setElevation(0f);

                            boolean didMove = act == MotionEvent.ACTION_UP
                                    && startIdx >= 0
                                    && curIdx >= 0
                                    && curIdx != startIdx
                                    && startIdx < rawIndices.size()
                                    && curIdx < rawIndices.size();

                            if (didMove) {
                                int rawFrom = rawIndices.get(startIdx);
                                int rawTo = rawIndices.get(curIdx);
                                NativeEngine.nativeMoveFavorite(rawFrom, rawTo);
                                NativeEngine.saveConfigToDisk(activity);
                                ctrl.host.onStateMutated(false);
                                startIdx = -1;
                                curIdx = -1;
                                rebuildImmediateRef[0].run();
                            } else {
                                row.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
                                int curCount = pinnedContainer.getChildCount();
                                for (int k = 0; k < curCount; k++) {
                                    if (k == startIdx) continue;
                                    pinnedContainer.getChildAt(k).animate().translationY(0f).setDuration(120).start();
                                }
                                startIdx = -1;
                                curIdx = -1;
                            }
                            return true;
                        }
                        return false;
                    }
                });
                row.addView(handle);

                // App icon
                ImageView iv = new ImageView(activity);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 30), SheetUiKit.dp(activity, 30));
                ilp.rightMargin = SheetUiKit.dp(activity, 10);
                iv.setLayoutParams(ilp);
                Bitmap bmp = ctrl.bridge.getProcessedIcon(pkg);
                if (bmp != null) iv.setImageBitmap(bmp);
                row.addView(iv);

                // App label
                TextView name = new TextView(activity);
                name.setText(app != null ? app.label : pkg);
                name.setTextColor(p.text);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                name.setTypeface(SheetUiKit.weightTypeface(600));
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(name);

                // Move Up (↑)
                TextView upBtn = new TextView(activity);
                upBtn.setText("↑");
                upBtn.setTextColor(p.text);
                upBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                upBtn.setTypeface(SheetUiKit.weightTypeface(700));
                upBtn.setGravity(Gravity.CENTER);
                upBtn.setLayoutParams(new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 34), SheetUiKit.dp(activity, 34)));
                if (idx == 0) {
                    upBtn.setAlpha(0.26f);
                    upBtn.setEnabled(false);
                } else {
                    upBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        NativeEngine.nativeMoveFavorite(rawIndices.get(idx), rawIndices.get(idx - 1));
                        NativeEngine.saveConfigToDisk(activity);
                        ctrl.host.onStateMutated(false);
                        rebuildRef[0].run();
                    });
                }
                row.addView(upBtn);

                // Move Down (↓)
                TextView downBtn = new TextView(activity);
                downBtn.setText("↓");
                downBtn.setTextColor(p.text);
                downBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                downBtn.setTypeface(SheetUiKit.weightTypeface(700));
                downBtn.setGravity(Gravity.CENTER);
                downBtn.setLayoutParams(new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 34), SheetUiKit.dp(activity, 34)));
                if (idx == count - 1) {
                    downBtn.setAlpha(0.26f);
                    downBtn.setEnabled(false);
                } else {
                    downBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        NativeEngine.nativeMoveFavorite(rawIndices.get(idx), rawIndices.get(idx + 1));
                        NativeEngine.saveConfigToDisk(activity);
                        ctrl.host.onStateMutated(false);
                        rebuildRef[0].run();
                    });
                }
                row.addView(downBtn);

                // Unpin (×)
                TextView removeBtn = new TextView(activity);
                removeBtn.setText("×");
                removeBtn.setTextColor(p.sub);
                removeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                removeBtn.setGravity(Gravity.CENTER);
                removeBtn.setLayoutParams(new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 34), SheetUiKit.dp(activity, 34)));
                removeBtn.setOnClickListener(v -> {
                    NativeEngine.nativeToggleFavorite(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    ctrl.host.onStateMutated(false);
                    CheckBox cb = checkBoxByPkg.get(pkg);
                    if (cb != null) {
                        suppressCheck[0] = true;
                        cb.setChecked(false);
                        suppressCheck[0] = false;
                    }
                    rebuildRef[0].run();
                });
                row.addView(removeBtn);

                pinnedContainer.addView(row);
            }
        };
        rebuildRef[0] = () -> rebuildPinned.accept(true);
        rebuildImmediateRef[0] = () -> rebuildPinned.accept(false);
        rebuildPinned.accept(false);

        // --- SECTION 2: ALL APPS ---
        body.addView(ctrl.sectionLabel(SheetUiKit.tr("All Apps", "Tất cả ứng dụng"), p));

        for (final AndroidBridge.LoadedApp app : ctrl.bridge.cachedApps) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(SheetUiKit.dp(activity, 8), SheetUiKit.dp(activity, 7), SheetUiKit.dp(activity, 6), SheetUiKit.dp(activity, 7));

            ImageView iv = new ImageView(activity);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(SheetUiKit.dp(activity, 28), SheetUiKit.dp(activity, 28));
            ilp.rightMargin = SheetUiKit.dp(activity, 12);
            iv.setLayoutParams(ilp);
            Bitmap bmp = ctrl.bridge.getProcessedIcon(app.packageName);
            if (bmp != null) iv.setImageBitmap(bmp);
            row.addView(iv);

            TextView lbl = new TextView(activity);
            lbl.setText(app.label);
            lbl.setTextColor(p.text);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            lbl.setTypeface(SheetUiKit.weightTypeface(500));
            lbl.setSingleLine(true);
            lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(lbl);

            final CheckBox cb = new CheckBox(activity);
            cb.setButtonTintList(ColorStateList.valueOf(p.accentText));
            cb.setChecked(initFavs.contains(app.packageName));
            cb.setOnCheckedChangeListener((b, ch) -> {
                if (suppressCheck[0]) return;
                NativeEngine.nativeToggleFavorite(app.packageName);
                NativeEngine.saveConfigToDisk(activity);
                ctrl.host.onStateMutated(false);
                rebuildRef[0].run();
            });
            checkBoxByPkg.put(app.packageName, cb);
            row.addView(cb);
            row.setOnClickListener(v -> cb.toggle());

            body.addView(row);
        }

        dlg.show();
    }

}
