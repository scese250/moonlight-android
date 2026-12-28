package com.limelight.profiles;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.ui.EdgeQuickMenuController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * In-stream dialog for managing per-application Windows .exe rules, toggling
 * automatic detection, and launching the per-profile onscreen button editor.
 */
public final class AppProfilesDialog {
    private static final String[] MOUSE_LABELS = {
            "Sin cambio",
            "Multi-touch",
            "Toque absoluto",
            "Trackpad (Natural)",
            "Trackpad (Gaming)",
            "Desactivado"
    };
    private static final int[] MOUSE_VALUES = {-1, 0, 1, 2, 3, 4};

    private static final String[] POS_LABELS = {"Sin cambio", "Abajo", "Arriba", "Derecha"};
    private static final String[] POS_VALUES = {"", "bottom", "top", "right"};

    private AppProfilesDialog() {}

    public static void show(@NonNull Game game, @NonNull Context dialogContext) {
        int pad = dp(dialogContext, 16);
        List<AppWatcherRule> rules = AppWatcherClient.parseRules(game.getAppWatcherRulesJson());

        LinearLayout root = new LinearLayout(dialogContext);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(dialogContext, 8), pad, dp(dialogContext, 8));

        TextView statusView = new TextView(dialogContext);
        statusView.setText(game.getAppWatcherStatusText());
        statusView.setTextSize(13f);
        statusView.setPadding(dp(dialogContext, 10), dp(dialogContext, 8), dp(dialogContext, 10), dp(dialogContext, 8));
        statusView.setBackgroundColor(Color.argb(40, 128, 128, 128));
        root.addView(statusView);

        CheckBox enableToggle = new CheckBox(dialogContext);
        enableToggle.setText("Activar deteccion automatica");
        enableToggle.setChecked(game.isAppWatcherEnabled());
        enableToggle.setPadding(0, dp(dialogContext, 8), 0, dp(dialogContext, 8));
        enableToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            game.setAppWatcherEnabled(isChecked);
            statusView.setText(game.getAppWatcherStatusText());
            statusView.postDelayed(() -> statusView.setText(game.getAppWatcherStatusText()), 1200);
        });
        root.addView(enableToggle);

        LinearLayout addRow = new LinearLayout(dialogContext);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);

        AlertDialog[] holder = new AlertDialog[1];

        Button pickRunningBtn = new Button(dialogContext);
        pickRunningBtn.setText("Elegir app abierta");
        pickRunningBtn.setAllCaps(false);
        LinearLayout.LayoutParams btnLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnLp1.rightMargin = dp(dialogContext, 4);
        pickRunningBtn.setLayoutParams(btnLp1);
        pickRunningBtn.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            showRunningAppsPicker(game, dialogContext, rules);
        });
        addRow.addView(pickRunningBtn);

        Button addManualBtn = new Button(dialogContext);
        addManualBtn.setText("Agregar .exe");
        addManualBtn.setAllCaps(false);
        LinearLayout.LayoutParams btnLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnLp2.leftMargin = dp(dialogContext, 4);
        addManualBtn.setLayoutParams(btnLp2);
        addManualBtn.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            AppWatcherRule fresh = new AppWatcherRule();
            String lastExe = game.getLastDetectedWindowsExe();
            if (lastExe != null && !lastExe.isEmpty()) {
                fresh.exeName = lastExe;
            }
            showRuleEditor(game, dialogContext, rules, fresh, true);
        });
        addRow.addView(addManualBtn);

        root.addView(addRow);

        TextView listHeader = new TextView(dialogContext);
        listHeader.setText(rules.isEmpty()
                ? "No hay perfiles creados. Usa un boton de arriba para crear uno."
                : "Perfiles guardados (" + rules.size() + "):");
        listHeader.setTypeface(null, Typeface.BOLD);
        listHeader.setPadding(0, dp(dialogContext, 12), 0, dp(dialogContext, 6));
        root.addView(listHeader);

        for (AppWatcherRule rule : rules) {
            LinearLayout row = new LinearLayout(dialogContext);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(dialogContext, 10), dp(dialogContext, 8), dp(dialogContext, 10), dp(dialogContext, 8));
            row.setBackgroundColor(Color.argb(28, 128, 128, 128));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            rowLp.bottomMargin = dp(dialogContext, 6);
            row.setLayoutParams(rowLp);

            TextView title = new TextView(dialogContext);
            title.setText(rule.getDisplayName());
            title.setTypeface(null, Typeface.BOLD);
            title.setTextSize(15f);
            row.addView(title);

            TextView summary = new TextView(dialogContext);
            summary.setText(buildRuleSummary(rule));
            summary.setTextSize(12f);
            row.addView(summary);

            row.setOnClickListener(v -> {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                showRuleEditor(game, dialogContext, rules, rule, false);
            });
            root.addView(row);
        }

        ScrollView scroll = new ScrollView(dialogContext);
        scroll.addView(root);

        holder[0] = new AlertDialog.Builder(dialogContext)
                .setTitle(R.string.game_menu_app_profiles)
                .setView(scroll)
                .setNeutralButton("Actualizar estado", (dialog, which) -> show(game, dialogContext))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String buildRuleSummary(AppWatcherRule rule) {
        List<String> parts = new ArrayList<>();
        if (rule.showKeyBoardController) {
            parts.add("Botones/Sticks");
        }
        if (rule.showVirtualController) {
            parts.add("Gamepad");
        }
        if (rule.mouseMode >= 0 && rule.mouseMode < MOUSE_VALUES.length - 1) {
            for (int i = 0; i < MOUSE_VALUES.length; i++) {
                if (MOUSE_VALUES[i] == rule.mouseMode) {
                    parts.add("Raton: " + MOUSE_LABELS[i]);
                    break;
                }
            }
        }
        if (rule.comboVisible) {
            parts.add("Combos");
        }
        if (parts.isEmpty()) {
            return "Sin controles activos";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private static void showRunningAppsPicker(Game game, Context dialogContext, List<AppWatcherRule> rules) {
        game.fetchRunningWindowsApps(apps -> {
            if (apps.isEmpty()) {
                Toast.makeText(dialogContext, R.string.app_profile_no_running, Toast.LENGTH_LONG).show();
                show(game, dialogContext);
                return;
            }
            String[] labels = new String[apps.size()];
            for (int i = 0; i < apps.size(); i++) {
                AppWatcherClient.AppInfo info = apps.get(i);
                labels[i] = info.title.isEmpty() ? info.exe : (info.exe + " - " + info.title);
            }
            new AlertDialog.Builder(dialogContext)
                    .setTitle(R.string.app_profile_pick_running)
                    .setItems(labels, (dialog, which) -> {
                        AppWatcherClient.AppInfo picked = apps.get(which);
                        AppWatcherRule existing = AppWatcherClient.resolveRule(rules, picked.exe, picked.title);
                        if (existing != null) {
                            showRuleEditor(game, dialogContext, rules, existing, false);
                        } else {
                            AppWatcherRule fresh = new AppWatcherRule();
                            fresh.exeName = picked.exe;
                            showRuleEditor(game, dialogContext, rules, fresh, true);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, (d, w) -> show(game, dialogContext))
                    .show();
        });
    }

    private static void showRuleEditor(
            Game game,
            Context dialogContext,
            List<AppWatcherRule> rules,
            AppWatcherRule rule,
            boolean isNew
    ) {
        int pad = dp(dialogContext, 16);
        LinearLayout form = new LinearLayout(dialogContext);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, dp(dialogContext, 8), pad, dp(dialogContext, 8));

        // Section: Program
        form.addView(createSectionLabel(dialogContext, "Programa"));

        TextView exeLabel = new TextView(dialogContext);
        exeLabel.setText("Ejecutable (.exe)");
        form.addView(exeLabel);

        EditText exeInput = new EditText(dialogContext);
        exeInput.setSingleLine(true);
        exeInput.setHint("ejemplo.exe");
        exeInput.setText(rule.exeName != null ? rule.exeName : "");
        form.addView(exeInput);

        TextView titleLabel = new TextView(dialogContext);
        titleLabel.setText("Filtro por titulo de ventana (opcional)");
        form.addView(titleLabel);

        EditText titleInput = new EditText(dialogContext);
        titleInput.setSingleLine(true);
        titleInput.setHint("Vacio = cualquier ventana del .exe");
        titleInput.setText(rule.titleFilter != null ? rule.titleFilter : "");
        form.addView(titleInput);

        // Section: Controls
        form.addView(createSectionLabel(dialogContext, "Controles en pantalla"));

        CheckBox chkKeyboardBtns = new CheckBox(dialogContext);
        chkKeyboardBtns.setText("Mostrar botones personalizados y sticks");
        chkKeyboardBtns.setChecked(rule.showKeyBoardController);
        form.addView(chkKeyboardBtns);

        CheckBox chkGamepad = new CheckBox(dialogContext);
        chkGamepad.setText("Mostrar mando virtual (Gamepad)");
        chkGamepad.setChecked(rule.showVirtualController);
        form.addView(chkGamepad);

        CheckBox chkEdgeMenu = new CheckBox(dialogContext);
        chkEdgeMenu.setText("Mostrar acceso rapido lateral");
        chkEdgeMenu.setChecked(rule.showEdgeQuickMenu);
        form.addView(chkEdgeMenu);

        TextView mouseLabel = new TextView(dialogContext);
        mouseLabel.setText("Modo de raton");
        mouseLabel.setPadding(0, dp(dialogContext, 6), 0, 0);
        form.addView(mouseLabel);

        Spinner mouseSpinner = new Spinner(dialogContext);
        mouseSpinner.setAdapter(new ArrayAdapter<>(dialogContext, android.R.layout.simple_spinner_dropdown_item, MOUSE_LABELS));
        int selMouse = 0;
        for (int i = 0; i < MOUSE_VALUES.length; i++) {
            if (MOUSE_VALUES[i] == rule.mouseMode) {
                selMouse = i;
                break;
            }
        }
        mouseSpinner.setSelection(selMouse);
        form.addView(mouseSpinner);

        // Section: Floating combos
        form.addView(createSectionLabel(dialogContext, "Combinaciones flotantes"));

        CheckBox chkComboVisible = new CheckBox(dialogContext);
        chkComboVisible.setText("Mostrar combinaciones flotantes");
        chkComboVisible.setChecked(rule.comboVisible);
        form.addView(chkComboVisible);

        final String[] selectedComboItems = {rule.comboItems != null ? rule.comboItems : ""};
        TextView comboSummary = new TextView(dialogContext);
        comboSummary.setText(formatComboSummary(selectedComboItems[0]));
        comboSummary.setTextSize(12f);
        form.addView(comboSummary);

        Button pickCombosBtn = new Button(dialogContext);
        pickCombosBtn.setText("Elegir combinaciones flotantes");
        pickCombosBtn.setAllCaps(false);
        pickCombosBtn.setOnClickListener(v -> showComboPicker(dialogContext, selectedComboItems, comboSummary));
        form.addView(pickCombosBtn);

        TextView comboPosLabel = new TextView(dialogContext);
        comboPosLabel.setText("Posicion de combinaciones");
        comboPosLabel.setPadding(0, dp(dialogContext, 6), 0, 0);
        form.addView(comboPosLabel);

        Spinner posSpinner = new Spinner(dialogContext);
        posSpinner.setAdapter(new ArrayAdapter<>(dialogContext, android.R.layout.simple_spinner_dropdown_item, POS_LABELS));
        int selPos = 0;
        for (int i = 0; i < POS_VALUES.length; i++) {
            if (POS_VALUES[i].equals(rule.comboPosition)) {
                selPos = i;
                break;
            }
        }
        posSpinner.setSelection(selPos);
        form.addView(posSpinner);

        // Section: Camera stick
        form.addView(createSectionLabel(dialogContext, "Stick de camara (Raton)"));

        TextView sensLabel = new TextView(dialogContext);
        sensLabel.setText("Sensibilidad (2 - 80)");
        form.addView(sensLabel);

        EditText sensInput = new EditText(dialogContext);
        sensInput.setSingleLine(true);
        sensInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        sensInput.setText(String.valueOf(rule.mouseStickSensitivity > 0 ? rule.mouseStickSensitivity : 18f));
        form.addView(sensInput);

        CheckBox chkInvertY = new CheckBox(dialogContext);
        chkInvertY.setText("Invertir eje Y");
        chkInvertY.setChecked(rule.mouseStickInvertY);
        form.addView(chkInvertY);

        TextView hint = new TextView(dialogContext);
        hint.setText("Guardar no cambia los controles si el programa no esta abierto en Windows. Usa \"Elegir botones\" para posicionar WASD, stick de camara y teclas de este perfil.");
        hint.setTextSize(12f);
        hint.setPadding(0, dp(dialogContext, 10), 0, 0);
        form.addView(hint);

        ScrollView scroll = new ScrollView(dialogContext);
        scroll.addView(form);

        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext)
                .setTitle(isNew ? "Nuevo perfil" : "Editar perfil")
                .setView(scroll)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    if (!applyFormToRule(exeInput, titleInput, chkKeyboardBtns, chkGamepad, chkEdgeMenu,
                            chkComboVisible, mouseSpinner, selectedComboItems[0], posSpinner, sensInput, chkInvertY, rule)) {
                        Toast.makeText(dialogContext, "Escribe el nombre del .exe", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (isNew) {
                        rules.add(rule);
                    }
                    game.onAppWatcherRuleSaved(rules, rule);
                    Toast.makeText(dialogContext, "Perfil guardado", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Elegir botones", (dialog, which) -> {
                    if (!applyFormToRule(exeInput, titleInput, chkKeyboardBtns, chkGamepad, chkEdgeMenu,
                            chkComboVisible, mouseSpinner, selectedComboItems[0], posSpinner, sensInput, chkInvertY, rule)) {
                        Toast.makeText(dialogContext, "Escribe el nombre del .exe", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    rule.showKeyBoardController = true;
                    if (isNew) {
                        rules.add(rule);
                    }
                    game.saveAppWatcherRules(rules);
                    game.editButtonsForRule(rule);
                });

        if (!isNew) {
            builder.setNegativeButton(R.string.app_profile_delete, (dialog, which) -> {
                rules.remove(rule);
                game.onAppWatcherRuleDeleted(rules, rule);
                Toast.makeText(dialogContext, "Perfil eliminado", Toast.LENGTH_SHORT).show();
            });
        } else {
            builder.setNegativeButton(android.R.string.cancel, null);
        }

        builder.show();
    }

    private static boolean applyFormToRule(
            EditText exeInput,
            EditText titleInput,
            CheckBox chkKeyboardBtns,
            CheckBox chkGamepad,
            CheckBox chkEdgeMenu,
            CheckBox chkComboVisible,
            Spinner mouseSpinner,
            String comboItems,
            Spinner posSpinner,
            EditText sensInput,
            CheckBox chkInvertY,
            AppWatcherRule rule
    ) {
        String exe = exeInput.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (exe.isEmpty()) {
            return false;
        }
        rule.exeName = exe;
        rule.titleFilter = titleInput.getText().toString().trim();
        rule.showKeyBoardController = chkKeyboardBtns.isChecked();
        rule.showVirtualController = chkGamepad.isChecked();
        rule.showEdgeQuickMenu = chkEdgeMenu.isChecked();
        rule.comboVisible = chkComboVisible.isChecked();
        rule.mouseMode = MOUSE_VALUES[mouseSpinner.getSelectedItemPosition()];
        rule.comboItems = comboItems != null ? comboItems.trim() : "";
        rule.comboPosition = POS_VALUES[posSpinner.getSelectedItemPosition()];
        try {
            rule.mouseStickSensitivity = Math.max(2f, Math.min(80f, Float.parseFloat(sensInput.getText().toString().trim())));
        } catch (Exception ignored) {
            rule.mouseStickSensitivity = 18f;
        }
        rule.mouseStickInvertY = chkInvertY.isChecked();
        return true;
    }

    private static void showComboPicker(Context dialogContext, String[] selectedComboItems, TextView summaryView) {
        String[] keys = EdgeQuickMenuController.getComboPresetKeys();
        String[] labels = EdgeQuickMenuController.getComboPresetLabels();
        Set<String> current = new LinkedHashSet<>();
        if (selectedComboItems[0] != null && !selectedComboItems[0].trim().isEmpty()) {
            for (String token : selectedComboItems[0].split(",")) {
                String t = token.trim();
                if (!t.isEmpty()) {
                    current.add(t);
                }
            }
        }
        boolean[] checked = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) {
            checked[i] = current.contains(keys[i]);
        }

        new AlertDialog.Builder(dialogContext)
                .setTitle("Elegir combinaciones flotantes")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Aceptar", (dialog, which) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < keys.length; i++) {
                        if (checked[i]) {
                            if (sb.length() > 0) {
                                sb.append(',');
                            }
                            sb.append(keys[i]);
                        }
                    }
                    selectedComboItems[0] = sb.toString();
                    summaryView.setText(formatComboSummary(selectedComboItems[0]));
                })
                .setNeutralButton("Usar actual", (dialog, which) -> {
                    selectedComboItems[0] = "";
                    summaryView.setText(formatComboSummary(""));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String formatComboSummary(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Actuales (sin cambio)";
        }
        String[] keys = EdgeQuickMenuController.getComboPresetKeys();
        String[] labels = EdgeQuickMenuController.getComboPresetLabels();
        StringBuilder sb = new StringBuilder();
        for (String token : raw.split(",")) {
            String t = token.trim();
            if (t.isEmpty()) {
                continue;
            }
            String display = t;
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(t)) {
                    display = labels[i];
                    break;
                }
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(display);
        }
        return sb.length() > 0 ? sb.toString() : "Actuales (sin cambio)";
    }

    private static View createSectionLabel(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextSize(14f);
        tv.setPadding(0, dp(context, 12), 0, dp(context, 4));
        return tv;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
