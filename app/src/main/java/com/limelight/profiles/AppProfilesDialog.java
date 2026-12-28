package com.limelight.profiles;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.ArrayAdapter;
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
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-stream dialog for managing per-application Windows .exe rules and launching
 * the per-profile onscreen button layout editor.
 */
public final class AppProfilesDialog {
    private AppProfilesDialog() {}

    public static void show(@NonNull Game game, @NonNull Context dialogContext) {
        List<AppWatcherRule> rules = AppWatcherClient.parseRules(game.getAppWatcherRulesJson());
        List<String> entries = new ArrayList<>();
        String lastExe = game.getLastDetectedWindowsExe();
        String header = (lastExe != null && !lastExe.isEmpty())
                ? game.getString(R.string.game_menu_app_profiles) + " (" + lastExe + ")"
                : game.getString(R.string.game_menu_app_profiles);

        entries.add(game.getString(R.string.app_profile_pick_running));
        entries.add(game.getString(R.string.app_profile_add_manual));
        for (AppWatcherRule r : rules) {
            entries.add(r.getDisplayName());
        }

        new AlertDialog.Builder(dialogContext)
                .setTitle(header)
                .setItems(entries.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        showRunningAppsPicker(game, dialogContext, rules);
                    } else if (which == 1) {
                        AppWatcherRule fresh = new AppWatcherRule();
                        if (lastExe != null && !lastExe.isEmpty()) {
                            fresh.exeName = lastExe;
                        }
                        showRuleEditor(game, dialogContext, rules, fresh, true);
                    } else {
                        AppWatcherRule existing = rules.get(which - 2);
                        showRuleEditor(game, dialogContext, rules, existing, false);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showRunningAppsPicker(Game game, Context dialogContext, List<AppWatcherRule> rules) {
        game.fetchRunningWindowsApps(apps -> {
            if (apps.isEmpty()) {
                Toast.makeText(dialogContext, R.string.app_profile_no_running, Toast.LENGTH_SHORT).show();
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
                    .setNegativeButton(android.R.string.cancel, null)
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
        int pad = Math.round(16 * dialogContext.getResources().getDisplayMetrics().density);
        LinearLayout form = new LinearLayout(dialogContext);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, pad, pad, pad);

        TextView exeLabel = new TextView(dialogContext);
        exeLabel.setText("Ejecutable (.exe)");
        form.addView(exeLabel);

        EditText exeInput = new EditText(dialogContext);
        exeInput.setSingleLine(true);
        exeInput.setHint("eldenring.exe");
        exeInput.setText(rule.exeName != null ? rule.exeName : "");
        form.addView(exeInput);

        TextView titleLabel = new TextView(dialogContext);
        titleLabel.setText("Filtro por titulo de ventana (opcional)");
        form.addView(titleLabel);

        EditText titleInput = new EditText(dialogContext);
        titleInput.setSingleLine(true);
        titleInput.setHint("vacio = cualquier ventana del .exe");
        titleInput.setText(rule.titleFilter != null ? rule.titleFilter : "");
        form.addView(titleInput);

        CheckBox chkKeyboardBtns = new CheckBox(dialogContext);
        chkKeyboardBtns.setText("Botones de teclado / Sticks (WASD + Camara)");
        chkKeyboardBtns.setChecked(rule.showKeyBoardController);
        form.addView(chkKeyboardBtns);

        CheckBox chkGamepad = new CheckBox(dialogContext);
        chkGamepad.setText("Mando virtual (Gamepad)");
        chkGamepad.setChecked(rule.showVirtualController);
        form.addView(chkGamepad);

        CheckBox chkEdgeMenu = new CheckBox(dialogContext);
        chkEdgeMenu.setText("Acceso rapido lateral");
        chkEdgeMenu.setChecked(rule.showEdgeQuickMenu);
        form.addView(chkEdgeMenu);

        CheckBox chkComboVisible = new CheckBox(dialogContext);
        chkComboVisible.setText("Combinaciones flotantes visibles");
        chkComboVisible.setChecked(rule.comboVisible);
        form.addView(chkComboVisible);

        TextView mouseLabel = new TextView(dialogContext);
        mouseLabel.setText("Modo de raton");
        form.addView(mouseLabel);

        String[] mouseLabels = {
                "Sin cambio",
                "Multi-touch",
                "Toque absoluto",
                "Trackpad (Natural)",
                "Trackpad (Gaming)",
                "Desactivado"
        };
        int[] mouseValues = {-1, 0, 1, 2, 3, 4};
        Spinner mouseSpinner = new Spinner(dialogContext);
        mouseSpinner.setAdapter(new ArrayAdapter<>(dialogContext, android.R.layout.simple_spinner_dropdown_item, mouseLabels));
        int selMouse = 0;
        for (int i = 0; i < mouseValues.length; i++) {
            if (mouseValues[i] == rule.mouseMode) {
                selMouse = i;
                break;
            }
        }
        mouseSpinner.setSelection(selMouse);
        form.addView(mouseSpinner);

        TextView comboItemsLabel = new TextView(dialogContext);
        comboItemsLabel.setText("Combinaciones (separadas por coma, vacio = actual)");
        form.addView(comboItemsLabel);

        EditText comboItemsInput = new EditText(dialogContext);
        comboItemsInput.setSingleLine(true);
        comboItemsInput.setHint(PreferenceConfiguration.DEFAULT_EDGE_COMBO_ITEMS);
        comboItemsInput.setText(rule.comboItems != null ? rule.comboItems : "");
        form.addView(comboItemsInput);

        TextView comboPosLabel = new TextView(dialogContext);
        comboPosLabel.setText("Posicion de combinaciones");
        form.addView(comboPosLabel);

        String[] posLabels = {"Sin cambio", "Abajo", "Arriba", "Derecha"};
        String[] posValues = {"", "bottom", "top", "right"};
        Spinner posSpinner = new Spinner(dialogContext);
        posSpinner.setAdapter(new ArrayAdapter<>(dialogContext, android.R.layout.simple_spinner_dropdown_item, posLabels));
        int selPos = 0;
        for (int i = 0; i < posValues.length; i++) {
            if (posValues[i].equals(rule.comboPosition)) {
                selPos = i;
                break;
            }
        }
        posSpinner.setSelection(selPos);
        form.addView(posSpinner);

        TextView sensLabel = new TextView(dialogContext);
        sensLabel.setText("Sensibilidad stick camara (2 - 80)");
        form.addView(sensLabel);

        EditText sensInput = new EditText(dialogContext);
        sensInput.setSingleLine(true);
        sensInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        sensInput.setText(String.valueOf(rule.mouseStickSensitivity > 0 ? rule.mouseStickSensitivity : 18f));
        form.addView(sensInput);

        CheckBox chkInvertY = new CheckBox(dialogContext);
        chkInvertY.setText("Invertir eje Y (stick camara)");
        chkInvertY.setChecked(rule.mouseStickInvertY);
        form.addView(chkInvertY);

        ScrollView scroll = new ScrollView(dialogContext);
        scroll.addView(form);

        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext)
                .setTitle(isNew ? R.string.app_profile_add_manual : R.string.game_menu_app_profiles)
                .setView(scroll)
                .setPositiveButton(R.string.edge_menu_save, (dialog, which) -> {
                    String exe = exeInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (exe.isEmpty()) {
                        return;
                    }
                    rule.exeName = exe;
                    rule.titleFilter = titleInput.getText().toString().trim();
                    rule.showKeyBoardController = chkKeyboardBtns.isChecked();
                    rule.showVirtualController = chkGamepad.isChecked();
                    rule.showEdgeQuickMenu = chkEdgeMenu.isChecked();
                    rule.comboVisible = chkComboVisible.isChecked();
                    rule.mouseMode = mouseValues[mouseSpinner.getSelectedItemPosition()];
                    rule.comboItems = comboItemsInput.getText().toString().trim();
                    rule.comboPosition = posValues[posSpinner.getSelectedItemPosition()];
                    try {
                        rule.mouseStickSensitivity = Math.max(2f, Math.min(80f, Float.parseFloat(sensInput.getText().toString().trim())));
                    } catch (Exception ignored) {
                        rule.mouseStickSensitivity = 18f;
                    }
                    rule.mouseStickInvertY = chkInvertY.isChecked();

                    if (isNew) {
                        rules.add(rule);
                    }
                    game.saveAppWatcherRules(rules);
                    game.applyAppWatcherRuleNow(rule);
                })
                .setNeutralButton(R.string.app_profile_edit_buttons, (dialog, which) -> {
                    String exe = exeInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (!exe.isEmpty()) {
                        rule.exeName = exe;
                        rule.titleFilter = titleInput.getText().toString().trim();
                        rule.showKeyBoardController = true;
                        rule.showVirtualController = chkGamepad.isChecked();
                        rule.showEdgeQuickMenu = chkEdgeMenu.isChecked();
                        rule.comboVisible = chkComboVisible.isChecked();
                        rule.mouseMode = mouseValues[mouseSpinner.getSelectedItemPosition()];
                        rule.comboItems = comboItemsInput.getText().toString().trim();
                        rule.comboPosition = posValues[posSpinner.getSelectedItemPosition()];
                        try {
                            rule.mouseStickSensitivity = Math.max(2f, Math.min(80f, Float.parseFloat(sensInput.getText().toString().trim())));
                        } catch (Exception ignored) {
                            rule.mouseStickSensitivity = 18f;
                        }
                        rule.mouseStickInvertY = chkInvertY.isChecked();
                        if (isNew) {
                            rules.add(rule);
                        }
                        game.saveAppWatcherRules(rules);
                        game.editButtonsForRule(rule);
                    }
                });

        if (!isNew) {
            builder.setNegativeButton(R.string.app_profile_delete, (dialog, which) -> {
                rules.remove(rule);
                game.saveAppWatcherRules(rules);
                game.restoreBaselineControls();
            });
        } else {
            builder.setNegativeButton(android.R.string.cancel, null);
        }

        builder.show();
    }
}
