package com.smartsms.pro.ui;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.CallLogAdapter;
import com.smartsms.pro.adapter.ConversationAdapter;
import com.smartsms.pro.backup.SmsBackupRestoreManager;
import com.smartsms.pro.model.Conversation;
import com.smartsms.pro.parser.SmartAiAssistant;
import com.smartsms.pro.parser.SmartSmsEngine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends AppCompatActivity {

    public static final String DEFAULT_BACKUP_URL = "https://daily.truecamhd.top/smsb/bs.php";
    public static final String DEFAULT_API_KEY    = "SMARTSMS_BACKUP_SECRET_2026";

    private final List<Conversation> allConversations = new ArrayList<>();
    private final List<Conversation> filteredConversations = new ArrayList<>();
    private final List<CallLogAdapter.CallRecord> allCalls = new ArrayList<>();
    private final List<CallLogAdapter.CallRecord> filteredCalls = new ArrayList<>();

    private ConversationAdapter smsAdapter;
    private CallLogAdapter callAdapter;
    private RecyclerView rvMainList;
    private SwipeRefreshLayout swipeRefresh;
    private TextView btnSetDefault, tvLargeTitle, tvCollapsedTitle, tvTotalCredit, tvTotalDebit;
    private TextView tvAiAnswerTitle, tvAiAnswerBody;
    private MaterialCardView cardFinanceSummary, cardAiAnswer;
    private View scrollFilterPills;
    private EditText etSearch;
    private BottomNavigationView bottomNav;
    private SharedPreferences prefs;

    private int currentTab = 0; // 0 = Messages, 1 = Calls, 2 = Banking
    private String selectedPill = "All";
    private String searchQuery = "";
    private String aiBankFilter = "";

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> refreshCurrentTab());

    private final ActivityResultLauncher<Intent> defaultRoleLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> checkDefaultSmsRole());

    private final ActivityResultLauncher<String[]> mainWallpaperPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Exception ignored) {}
                    prefs.edit()
                            .putString("chat_bg_type", "image")
                            .putString("chat_bg_value", uri.toString())
                            .apply();
                    Toast.makeText(this, "Chat wallpaper saved!", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);

        AppBarLayout appBarMain = findViewById(R.id.appBarMain);
        rvMainList = findViewById(R.id.rvMainList);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        btnSetDefault = findViewById(R.id.btnSetDefault);
        tvLargeTitle = findViewById(R.id.tvLargeTitle);
        tvCollapsedTitle = findViewById(R.id.tvCollapsedTitle);
        cardFinanceSummary = findViewById(R.id.cardFinanceSummary);
        cardAiAnswer = findViewById(R.id.cardAiAnswer);
        tvAiAnswerTitle = findViewById(R.id.tvAiAnswerTitle);
        tvAiAnswerBody = findViewById(R.id.tvAiAnswerBody);
        scrollFilterPills = findViewById(R.id.scrollFilterPills);
        tvTotalCredit = findViewById(R.id.tvTotalCredit);
        tvTotalDebit = findViewById(R.id.tvTotalDebit);
        etSearch = findViewById(R.id.etSearch);
        ChipGroup chipGroupFilters = findViewById(R.id.chipGroupFilters);
        bottomNav = findViewById(R.id.bottomNav);

        appBarMain.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            int totalScrollRange = appBarLayout.getTotalScrollRange();
            if (totalScrollRange == 0) return;
            float ratio = Math.abs(verticalOffset) / (float) totalScrollRange;
            tvLargeTitle.setAlpha(Math.max(0f, 1f - (ratio * 1.4f)));
            tvCollapsedTitle.setAlpha(Math.min(1f, Math.max(0f, (ratio - 0.4f) * 1.7f)));
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (cardAiAnswer.getVisibility() == View.VISIBLE || !searchQuery.isEmpty()) {
                    etSearch.setText("");
                    cardAiAnswer.setVisibility(View.GONE);
                    aiBankFilter = "";
                    applyFilters();
                } else if (currentTab != 0) {
                    bottomNav.setSelectedItemId(0);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        findViewById(R.id.btnCloseAiCard).setOnClickListener(v -> {
            cardAiAnswer.setVisibility(View.GONE);
            aiBankFilter = "";
            etSearch.setText("");
            applyFilters();
        });

        findViewById(R.id.btnAskAiPresets).setOnClickListener(v -> showAiPresetsDialog());

        findViewById(R.id.btnIosSettings).setOnClickListener(v -> showWebSettingsDialog());
        findViewById(R.id.btnIosCompose).setOnClickListener(v -> {
            if (currentTab == 1) {
                startActivity(new Intent(Intent.ACTION_DIAL));
            } else {
                Intent intent = new Intent(this, ChatActivity.class);
                intent.putExtra("is_new", true);
                openChatSmoothly(intent);
            }
        });

        bottomNav.getMenu().add(Menu.NONE, 0, 0, "Messages").setIcon(android.R.drawable.ic_dialog_email);
        bottomNav.getMenu().add(Menu.NONE, 1, 1, "Calls").setIcon(android.R.drawable.ic_menu_call);
        bottomNav.getMenu().add(Menu.NONE, 2, 2, "Banking").setIcon(android.R.drawable.ic_menu_agenda);

        rvMainList.setLayoutManager(new LinearLayoutManager(this));
        smsAdapter = new ConversationAdapter(this, filteredConversations, new ConversationAdapter.OnConversationAction() {
            @Override
            public void onClick(Conversation conv) {
                Intent intent = new Intent(MainActivity.this, ChatActivity.class);
                intent.putExtra("address", conv.address);
                intent.putExtra("name", conv.displayName);
                openChatSmoothly(intent);
            }

            @Override
            public void onTogglePin(Conversation conv) {
                togglePinAddress(conv.address);
            }

            @Override
            public void onArchive(Conversation conv) {
                archiveAddress(conv.address);
            }
        });
        callAdapter = new CallLogAdapter(this, filteredCalls);
        rvMainList.setAdapter(smsAdapter);

        setupSwipeGestures();

        bottomNav.setOnItemSelectedListener(item -> {
            currentTab = item.getItemId();
            updateTabUI();
            return true;
        });

        btnSetDefault.setOnClickListener(v -> requestDefaultSmsRole());

        swipeRefresh.setOnRefreshListener(() -> {
            refreshCurrentTab();
            swipeRefresh.setRefreshing(false);
        });

        chipGroupFilters.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.chipPersonal)) selectedPill = "PERSONAL";
            else if (checkedIds.contains(R.id.chipOtp)) selectedPill = "OTP";
            else if (checkedIds.contains(R.id.chipPromo)) selectedPill = "PROMO";
            else if (checkedIds.contains(R.id.chipScam)) selectedPill = "SCAM";
            else selectedPill = "All";
            applyFilters();
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String raw = s.toString().trim();
                SmartAiAssistant.AiQueryAnswer aiAns = SmartAiAssistant.askInboxAi(MainActivity.this, raw);
                if (aiAns.isAiQuery) {
                    cardAiAnswer.setVisibility(View.VISIBLE);
                    tvAiAnswerTitle.setText(aiAns.title);
                    tvAiAnswerBody.setText(aiAns.answer);
                    aiBankFilter = aiAns.filterKeyword.toLowerCase(Locale.US);
                    searchQuery = "";
                } else {
                    cardAiAnswer.setVisibility(View.GONE);
                    aiBankFilter = "";
                    searchQuery = raw.toLowerCase(Locale.US);
                }
                applyFilters();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        checkPermissionsAndLoad();
    }

    private void showAiPresetsDialog() {
        String[] presets = {
                "This month bank income (මේ මාසේ ආපු ගාණ)",
                "This month spent (මේ මාසේ වියදම්)",
                "Today bank summary (අද බැංකු විස්තර)",
                "ComBank total this month",
                "BOC total this month",
                "Today OTP summary"
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle("✨ Ask Offline AI")
                .setItems(presets, (d, which) -> etSearch.setText(presets[which]))
                .setNegativeButton("Close", null)
                .show();
    }

    private void openChatSmoothly(Intent intent) {
        startActivity(intent);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out);
        } else {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }
    }

    private void showWebSettingsDialog() {
        String currentUrl = prefs.getString("backup_url", DEFAULT_BACKUP_URL);
        String currentKey = prefs.getString("backup_api_key", DEFAULT_API_KEY);
        String savedVaultPass = prefs.getString("vault_enc_password", "");
        boolean isBlue = prefs.getBoolean("ios_blue_theme", false);

        ScrollView scrollView = new ScrollView(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(48, 24, 48, 16);
        scrollView.addView(container);

        TextView lblVault = new TextView(this);
        lblVault.setText("🔒 AES-256 Encrypted Vault & iOS Appearance");
        lblVault.setTextSize(13f);
        lblVault.setTextColor(Color.parseColor("#007AFF"));
        container.addView(lblVault);

        MaterialButton btnFullBackup = new MaterialButton(this);
        btnFullBackup.setText("Encrypt & Backup All SMS to Web");
        btnFullBackup.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#007AFF")));
        container.addView(btnFullBackup);

        MaterialButton btnFullRestore = new MaterialButton(this);
        btnFullRestore.setText("Decrypt & Restore All SMS from Web");
        btnFullRestore.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#34C759")));
        container.addView(btnFullRestore);

        MaterialButton btnBubbleTheme = new MaterialButton(this);
        btnBubbleTheme.setText(isBlue ? "Bubble Color: iMessage Blue (Tap to Switch)" : "Bubble Color: SMS Green (Tap to Switch)");
        btnBubbleTheme.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor(isBlue ? "#007AFF" : "#34C759")));
        container.addView(btnBubbleTheme);

        MaterialButton btnWallpaper = new MaterialButton(this);
        btnWallpaper.setText("Change Chat Background / Wallpaper");
        btnWallpaper.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#5856D6")));
        container.addView(btnWallpaper);

        TextView lblVaultPass = new TextView(this);
        lblVaultPass.setText("\nVault Encryption Password (Keep Secret):");
        lblVaultPass.setTextSize(12f);
        container.addView(lblVaultPass);

        final EditText etVaultPass = new EditText(this);
        etVaultPass.setText(savedVaultPass);
        etVaultPass.setHint("Set your private AES-256 password");
        etVaultPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        container.addView(etVaultPass);

        TextView lblUrl = new TextView(this);
        lblUrl.setText("\nWeb Backup / Payment API URL:");
        lblUrl.setTextSize(12f);
        container.addView(lblUrl);

        final EditText etUrl = new EditText(this);
        etUrl.setText(currentUrl);
        etUrl.setHint("https://daily.truecamhd.top/smsb/bs.php");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        container.addView(etUrl);

        TextView lblKey = new TextView(this);
        lblKey.setText("\nAPI Secret Key:");
        lblKey.setTextSize(12f);
        container.addView(lblKey);

        final EditText etKey = new EditText(this);
        etKey.setText(currentKey);
        etKey.setHint("SMARTSMS_BACKUP_SECRET_2026");
        etKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        container.addView(etKey);

        TextView lblLog = new TextView(this);
        lblLog.setText("\nLast Auto-Reply Activity Log:");
        lblLog.setTextSize(12f);
        container.addView(lblLog);

        TextView tvLog = new TextView(this);
        String logText = prefs.getString("last_autoreply_log", "No auto-reply requests yet.");
        tvLog.setText(logText);
        tvLog.setTextSize(11f);
        tvLog.setPadding(0, 8, 0, 0);
        container.addView(tvLog);

        AlertDialog settingsDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Settings")
                .setView(scrollView)
                .setPositiveButton("Save", (dialog, which) -> {
                    String newUrl = etUrl.getText().toString().trim();
                    String newKey = etKey.getText().toString().trim();
                    String newPass = etVaultPass.getText().toString().trim();
                    if (newUrl.isEmpty()) newUrl = DEFAULT_BACKUP_URL;
                    if (!newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                        newUrl = "https://" + newUrl;
                    }
                    if (newKey.isEmpty()) newKey = DEFAULT_API_KEY;

                    prefs.edit()
                            .putString("backup_url", newUrl)
                            .putString("backup_api_key", newKey)
                            .putString("vault_enc_password", newPass)
                            .apply();
                    Toast.makeText(this, "Settings Saved", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Open Web Vault", (dialog, which) -> {
                    String urlToOpen = etUrl.getText().toString().trim();
                    String keyToUse  = etKey.getText().toString().trim();
                    if (urlToOpen.isEmpty()) urlToOpen = DEFAULT_BACKUP_URL;
                    if (!urlToOpen.startsWith("http")) urlToOpen = "https://" + urlToOpen;
                    String fullDashUrl = urlToOpen + (urlToOpen.contains("?") ? "&" : "?") + "key=" + Uri.encode(keyToUse);
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fullDashUrl)));
                })
                .setNegativeButton("Close", null)
                .create();

        btnFullBackup.setOnClickListener(v -> {
            String pass = etVaultPass.getText().toString().trim();
            settingsDialog.dismiss();
            promptVaultPasswordAndRun(true, pass);
        });

        btnFullRestore.setOnClickListener(v -> {
            String pass = etVaultPass.getText().toString().trim();
            settingsDialog.dismiss();
            promptVaultPasswordAndRun(false, pass);
        });

        btnBubbleTheme.setOnClickListener(v -> {
            boolean next = !prefs.getBoolean("ios_blue_theme", false);
            prefs.edit().putBoolean("ios_blue_theme", next).apply();
            btnBubbleTheme.setText(next ? "Bubble Color: iMessage Blue (Tap to Switch)" : "Bubble Color: SMS Green (Tap to Switch)");
            btnBubbleTheme.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor(next ? "#007AFF" : "#34C759")));
        });

        btnWallpaper.setOnClickListener(v -> {
            settingsDialog.dismiss();
            showGlobalWallpaperPicker();
        });

        settingsDialog.show();
    }

    private void promptVaultPasswordAndRun(boolean isBackup, String prefilledPass) {
        final EditText inputPass = new EditText(this);
        inputPass.setHint("Enter AES-256 Vault Password");
        inputPass.setText(prefilledPass);
        inputPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        inputPass.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(this)
                .setTitle(isBackup ? "Encrypt & Backup SMS" : "Decrypt & Restore SMS")
                .setMessage(isBackup
                        ? "All SMS will be encrypted on your phone with AES-256 before uploading. Remember this password to restore later!"
                        : "Enter the same AES-256 password used during backup to decrypt and restore your messages.")
                .setView(inputPass)
                .setPositiveButton(isBackup ? "Start Backup" : "Start Restore", (d, w) -> {
                    String pass = inputPass.getText().toString().trim();
                    if (pass.length() < 4) {
                        Toast.makeText(this, "Password must be at least 4 characters!", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs.edit().putString("vault_enc_password", pass).apply();
                    runBatchOperationWithDialog(isBackup, pass);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showGlobalWallpaperPicker() {
        String[] options = {
                "Default (System Theme)",
                "Choose Photo from Gallery...",
                "Midnight OLED Black (#000000)",
                "Deep Navy Night (#0B1426)",
                "Soft iOS Sky (#EAF4FF)",
                "Mint Breeze (#ECFDF5)",
                "Warm Sand (#FDF8F2)"
        };

        new MaterialAlertDialogBuilder(this)
                .setTitle("Chat Background")
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            prefs.edit().putString("chat_bg_type", "default").remove("chat_bg_value").apply();
                            Toast.makeText(this, "Reset to default background", Toast.LENGTH_SHORT).show();
                            break;
                        case 1:
                            mainWallpaperPicker.launch(new String[]{"image/*"});
                            break;
                        case 2:
                            saveBgColor("#000000");
                            break;
                        case 3:
                            saveBgColor("#0B1426");
                            break;
                        case 4:
                            saveBgColor("#EAF4FF");
                            break;
                        case 5:
                            saveBgColor("#ECFDF5");
                            break;
                        case 6:
                            saveBgColor("#FDF8F2");
                            break;
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveBgColor(String hex) {
        prefs.edit().putString("chat_bg_type", "color").putString("chat_bg_value", hex).apply();
        Toast.makeText(this, "Chat background updated!", Toast.LENGTH_SHORT).show();
    }

    private void runBatchOperationWithDialog(boolean isBackup, String vaultPassword) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(52, 36, 52, 24);

        TextView tvStatus = new TextView(this);
        tvStatus.setText(isBackup ? "Starting encrypted backup..." : "Starting decrypted restore...");
        tvStatus.setTextSize(14f);
        box.addView(tvStatus);

        ProgressBar progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 28;
        progressBar.setLayoutParams(lp);
        box.addView(progressBar);

        AtomicBoolean cancelFlag = new AtomicBoolean(false);

        AlertDialog progressDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(isBackup ? "AES-256 Encrypted Backup" : "AES-256 Safe Restore")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("Stop / Cancel", (d, w) -> cancelFlag.set(true))
                .create();

        progressDialog.show();

        SmsBackupRestoreManager.ProgressCallback callback = new SmsBackupRestoreManager.ProgressCallback() {
            @Override
            public void onProgress(int current, int total, String status) {
                tvStatus.setText(status);
                if (total > 0) {
                    int pct = (int) ((current * 100L) / total);
                    progressBar.setProgress(pct);
                }
            }

            @Override
            public void onComplete(boolean success, String summary) {
                progressDialog.dismiss();
                if (!isBackup && success) {
                    loadSmsThreads();
                }
                new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle(success ? "Completed" : "Notice")
                        .setMessage(summary)
                        .setPositiveButton("OK", null)
                        .show();
            }
        };

        if (isBackup) {
            SmsBackupRestoreManager.startFullBackup(this, vaultPassword, cancelFlag, callback);
        } else {
            SmsBackupRestoreManager.startFullRestore(this, vaultPassword, cancelFlag, callback);
        }
    }

    private void setupSwipeGestures() {
        ItemTouchHelper.SimpleCallback swipeCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            @Override
            public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                return currentTab == 1 ? 0 : super.getSwipeDirs(recyclerView, viewHolder);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int pos = viewHolder.getAdapterPosition();
                if (pos < 0 || pos >= filteredConversations.size()) return;
                Conversation target = filteredConversations.get(pos);

                if (direction == ItemTouchHelper.LEFT) {
                    archiveAddress(target.address);
                } else if (direction == ItemTouchHelper.RIGHT) {
                    togglePinAddress(target.address);
                }
            }

            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh,
                                    float dX, float dY, int actionState, boolean isCurrentlyActive) {
                View itemView = vh.itemView;
                Paint paint = new Paint();
                Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                textPaint.setColor(Color.WHITE);
                textPaint.setTextSize(36f);
                textPaint.setFakeBoldText(true);

                if (dX > 0) {
                    paint.setColor(Color.parseColor("#FF9500"));
                    c.drawRect((float) itemView.getLeft(), (float) itemView.getTop(), dX, (float) itemView.getBottom(), paint);
                    c.drawText("Pin", itemView.getLeft() + 45f, itemView.getTop() + (itemView.getHeight() / 2f) + 12f, textPaint);
                } else if (dX < 0) {
                    paint.setColor(Color.parseColor("#FF3B30"));
                    c.drawRect((float) itemView.getRight() + dX, (float) itemView.getTop(), (float) itemView.getRight(), (float) itemView.getBottom(), paint);
                    c.drawText("Hide", itemView.getRight() - 130f, itemView.getTop() + (itemView.getHeight() / 2f) + 12f, textPaint);
                }
                super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive);
            }
        };
        new ItemTouchHelper(swipeCallback).attachToRecyclerView(rvMainList);
    }

    private void togglePinAddress(String address) {
        Set<String> pinned = new HashSet<>(prefs.getStringSet("pinned_chats", new HashSet<>()));
        boolean nowPinned;
        if (pinned.contains(address)) {
            pinned.remove(address);
            nowPinned = false;
        } else {
            pinned.add(address);
            nowPinned = true;
        }
        prefs.edit().putStringSet("pinned_chats", pinned).apply();
        Toast.makeText(this, nowPinned ? "Pinned" : "Unpinned", Toast.LENGTH_SHORT).show();
        loadSmsThreads();
    }

    private void archiveAddress(String address) {
        Set<String> archived = new HashSet<>(prefs.getStringSet("archived_chats", new HashSet<>()));
        archived.add(address);
        prefs.edit().putStringSet("archived_chats", archived).apply();
        loadSmsThreads();

        Snackbar.make(rvMainList, "Conversation hidden", Snackbar.LENGTH_LONG)
                .setAction("Undo", v -> {
                    Set<String> restore = new HashSet<>(prefs.getStringSet("archived_chats", new HashSet<>()));
                    restore.remove(address);
                    prefs.edit().putStringSet("archived_chats", restore).apply();
                    loadSmsThreads();
                }).show();
    }

    private void updateTabUI() {
        if (currentTab == 0) {
            tvLargeTitle.setText("Messages");
            tvCollapsedTitle.setText("Messages");
            scrollFilterPills.setVisibility(View.VISIBLE);
            cardFinanceSummary.setVisibility(View.GONE);
            rvMainList.setAdapter(smsAdapter);
            applyFilters();
        } else if (currentTab == 1) {
            tvLargeTitle.setText("Recents");
            tvCollapsedTitle.setText("Recents");
            scrollFilterPills.setVisibility(View.GONE);
            cardFinanceSummary.setVisibility(View.GONE);
            rvMainList.setAdapter(callAdapter);
            loadCallLogs();
        } else {
            tvLargeTitle.setText("Banking");
            tvCollapsedTitle.setText("Banking");
            scrollFilterPills.setVisibility(View.GONE);
            cardFinanceSummary.setVisibility(View.VISIBLE);
            rvMainList.setAdapter(smsAdapter);
            applyFilters();
        }
    }

    private void refreshCurrentTab() {
        loadSmsThreads();
        if (currentTab == 1) loadCallLogs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkDefaultSmsRole();
        refreshCurrentTab();
    }

    private void checkDefaultSmsRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                btnSetDefault.setVisibility(roleManager.isRoleHeld(RoleManager.ROLE_SMS) ? View.GONE : View.VISIBLE);
            }
        } else {
            String defaultPkg = Telephony.Sms.getDefaultSmsPackage(this);
            btnSetDefault.setVisibility(getPackageName().equals(defaultPkg) ? View.GONE : View.VISIBLE);
        }
    }

    private void requestDefaultSmsRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                defaultRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS));
            }
        } else {
            Intent intent = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
            intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
            startActivity(intent);
        }
    }

    private void checkPermissionsAndLoad() {
        List<String> needed = new ArrayList<>();
        String[] perms = {
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.CALL_PHONE
        };
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        if (!needed.isEmpty()) {
            permissionLauncher.launch(needed.toArray(new String[0]));
        } else {
            loadSmsThreads();
        }
    }

    private void loadCallLogs() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        allCalls.clear();
        try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION},
                null, null, CallLog.Calls.DATE + " DESC LIMIT 150")) {
            if (c != null) {
                while (c.moveToNext()) {
                    CallLogAdapter.CallRecord r = new CallLogAdapter.CallRecord();
                    r.name = c.getString(0);
                    r.number = c.getString(1);
                    r.type = c.getInt(2);
                    r.date = c.getLong(3);
                    r.duration = c.getLong(4);
                    allCalls.add(r);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        applyFilters();
    }

    private void loadSmsThreads() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        Set<String> pinnedSet = prefs.getStringSet("pinned_chats", new HashSet<>());
        Set<String> archivedSet = prefs.getStringSet("archived_chats", new HashSet<>());

        Map<String, Conversation> map = new LinkedHashMap<>();
        double totalCredit = 0.0;
        double totalDebit = 0.0;

        Uri uri = Uri.parse("content://sms");
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{"_id", "thread_id", "address", "body", "date", "read"},
                null, null, "date DESC LIMIT 500")) {

            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String address = cursor.getString(2);
                    if (address == null || address.trim().isEmpty()) continue;
                    if (archivedSet.contains(address)) continue;

                    boolean unreadRow = cursor.getInt(5) == 0;

                    if (!map.containsKey(address)) {
                        Conversation c = new Conversation();
                        c.threadId = cursor.getLong(1);
                        c.address = address;
                        c.snippet = cursor.getString(3);
                        c.date = cursor.getLong(4);
                        c.isUnread = unreadRow;
                        c.unreadCount = unreadRow ? 1 : 0;
                        c.isPinned = pinnedSet.contains(address);
                        resolveContactInfo(c);

                        SmartSmsEngine.analyzeConversation(c);
                        SmartAiAssistant.enhanceConversationWithAi(c);

                        if ("BANKING".equals(c.category) && c.bankAmount > 0) {
                            if (c.isCredit) totalCredit += c.bankAmount;
                            else totalDebit += c.bankAmount;
                        }
                        map.put(address, c);
                    } else if (unreadRow) {
                        map.get(address).unreadCount++;
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        tvTotalCredit.setText(String.format(Locale.US, "Rs. %,.2f", totalCredit));
        tvTotalDebit.setText(String.format(Locale.US, "Rs. %,.2f", totalDebit));

        List<Conversation> pinnedList = new ArrayList<>();
        List<Conversation> regularList = new ArrayList<>();
        for (Conversation c : map.values()) {
            if (c.isPinned) pinnedList.add(c);
            else regularList.add(c);
        }

        allConversations.clear();
        allConversations.addAll(pinnedList);
        allConversations.addAll(regularList);
        applyFilters();
    }

    private void resolveContactInfo(Conversation conv) {
        conv.displayName = conv.address;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(conv.address));
            try (Cursor c = getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI},
                    null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    conv.displayName = c.getString(0);
                    conv.photoUri = c.getString(1);
                }
            }
        } catch (Exception ignored) {}
    }

    private void applyFilters() {
        if (currentTab == 1) {
            filteredCalls.clear();
            for (CallLogAdapter.CallRecord r : allCalls) {
                boolean match = searchQuery.isEmpty()
                        || (r.name != null && r.name.toLowerCase().contains(searchQuery))
                        || (r.number != null && r.number.toLowerCase().contains(searchQuery));
                if (match) filteredCalls.add(r);
            }
            callAdapter.notifyDataSetChanged();
            return;
        }

        filteredConversations.clear();
        for (Conversation c : allConversations) {
            boolean matchesTab;
            if (!aiBankFilter.isEmpty()) {
                matchesTab = "BANKING".equalsIgnoreCase(c.category)
                        && c.address != null && c.address.toLowerCase(Locale.US).contains(aiBankFilter);
            } else if (currentTab == 2) {
                matchesTab = "BANKING".equalsIgnoreCase(c.category);
            } else if ("SCAM".equalsIgnoreCase(selectedPill)) {
                matchesTab = "SCAM".equalsIgnoreCase(c.category);
            } else {
                // Hide SCAM messages from main inbox unless SCAM pill is selected
                if ("SCAM".equalsIgnoreCase(c.category)) continue;
                matchesTab = "All".equalsIgnoreCase(selectedPill) || selectedPill.equalsIgnoreCase(c.category);
            }

            boolean matchesQuery = searchQuery.isEmpty()
                    || (c.address != null && c.address.toLowerCase().contains(searchQuery))
                    || (c.displayName != null && c.displayName.toLowerCase().contains(searchQuery))
                    || (c.snippet != null && c.snippet.toLowerCase().contains(searchQuery));

            if (matchesTab && matchesQuery) {
                filteredConversations.add(c);
            }
        }
        smsAdapter.notifyDataSetChanged();
    }
}
