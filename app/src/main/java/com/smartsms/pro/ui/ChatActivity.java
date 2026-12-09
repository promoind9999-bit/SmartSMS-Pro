package com.smartsms.pro.ui;

import android.Manifest;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.ChatAdapter;
import com.smartsms.pro.model.SmsItem;
import com.smartsms.pro.parser.SmartAiAssistant;
import com.smartsms.pro.parser.SmartAiReplyEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatActivity extends AppCompatActivity {

    private String targetAddress;
    private String displayName;
    private boolean isNewChat;
    private EditText etRecipient, etMessageInput;
    private TextView tvChatTitle, tvChatAvatar, tvSelectedCount, btnSendSms, btnIosPlusMenu;
    private RelativeLayout layoutNormalHeader;
    private LinearLayout layoutSelectionHeader, layoutRecipientRow;
    private FrameLayout layoutChatBackdrop;
    private ImageView ivChatWallpaper;
    private ChipGroup chipGroupReplies;
    private RecyclerView rvMessages;
    private ChatAdapter chatAdapter;
    private final List<SmsItem> smsList = new ArrayList<>();

    private List<SubscriptionInfo> activeSims = new ArrayList<>();
    private int currentSimIndex = 0;

    private final ActivityResultLauncher<Intent> contactPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                    Uri contactUri = result.getData().getData();
                    String[] projection = {
                            ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                    };
                    try (Cursor cursor = getContentResolver().query(contactUri, projection, null, null, null)) {
                        if (cursor != null && cursor.moveToFirst()) {
                            String number = cursor.getString(0);
                            String name = cursor.getString(1);
                            if (number != null) {
                                String cleanNumber = number.replaceAll("[\\s\\-()]", "");
                                etRecipient.setText(cleanNumber);
                                targetAddress = cleanNumber;
                                displayName = (name != null && !name.isEmpty()) ? name : cleanNumber;
                                tvChatTitle.setText(displayName + " ›");
                                tvChatAvatar.setText(displayName.substring(0, 1).toUpperCase());
                                loadChatHistory();
                                refreshAiSmartReplies();
                            }
                        }
                    } catch (Exception e) {
                        Toast.makeText(this, "Could not read contact", Toast.LENGTH_SHORT).show();
                    }
                }
            });

    private final ActivityResultLauncher<String[]> wallpaperPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Exception ignored) {}
                    SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
                    prefs.edit()
                            .putString("chat_bg_type", "image")
                            .putString("chat_bg_value", uri.toString())
                            .apply();
                    applyChatWallpaper();
                    Toast.makeText(this, "Chat background updated", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        layoutNormalHeader = findViewById(R.id.layoutNormalHeader);
        layoutSelectionHeader = findViewById(R.id.layoutSelectionHeader);
        layoutRecipientRow = findViewById(R.id.layoutRecipientRow);
        layoutChatBackdrop = findViewById(R.id.layoutChatBackdrop);
        ivChatWallpaper = findViewById(R.id.ivChatWallpaper);
        tvSelectedCount = findViewById(R.id.tvSelectedCount);
        tvChatTitle = findViewById(R.id.tvChatTitle);
        tvChatAvatar = findViewById(R.id.tvChatAvatar);
        etRecipient = findViewById(R.id.etRecipient);
        etMessageInput = findViewById(R.id.etMessageInput);
        btnSendSms = findViewById(R.id.btnSendSms);
        btnIosPlusMenu = findViewById(R.id.btnIosPlusMenu);
        chipGroupReplies = findViewById(R.id.chipGroupReplies);
        rvMessages = findViewById(R.id.rvMessages);

        targetAddress = getIntent().getStringExtra("address");
        displayName = getIntent().getStringExtra("name");
        isNewChat = getIntent().getBooleanExtra("is_new", false);

        if (targetAddress == null && getIntent().getData() != null) {
            targetAddress = getIntent().getData().getSchemeSpecificPart();
        }

        applyChatWallpaper();
        updateSendButtonColor();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (chatAdapter != null && !chatAdapter.getSelectedIds().isEmpty()) {
                    chatAdapter.clearSelection();
                } else {
                    navigateBackSmoothly();
                }
            }
        });

        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setShape(GradientDrawable.OVAL);
        plusBg.setColor(Color.parseColor("#268E8E93"));
        btnIosPlusMenu.setBackground(plusBg);

        findViewById(R.id.btnBack).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        findViewById(R.id.btnPickContact).setOnClickListener(v -> {
            Intent pickIntent = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
            contactPickerLauncher.launch(pickIntent);
        });

        findViewById(R.id.btnCallContact).setOnClickListener(v -> {
            String num = (layoutRecipientRow.getVisibility() == View.VISIBLE)
                    ? etRecipient.getText().toString().trim()
                    : targetAddress;
            if (num != null && !num.isEmpty()) {
                try {
                    startActivity(new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + num)));
                } catch (SecurityException e) {
                    startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num)));
                }
            }
        });

        findViewById(R.id.layoutCenterContact).setOnClickListener(v -> showIosContactPosterSheet());

        btnIosPlusMenu.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            popup.getMenu().add("Change Chat Background");
            popup.getMenu().add("Toggle iMessage Blue / SMS Green");
            popup.getMenu().add("Switch SIM Card");
            popup.getMenu().add("Pick Contact from Phonebook");
            popup.getMenu().add("Save Payment SMS to User ID");
            popup.setOnMenuItemClickListener(item -> {
                String t = item.getTitle().toString();
                if ("Change Chat Background".equals(t)) {
                    showWallpaperChooserDialog();
                } else if (t.startsWith("Toggle iMessage")) {
                    SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
                    boolean next = !prefs.getBoolean("ios_blue_theme", false);
                    prefs.edit().putBoolean("ios_blue_theme", next).apply();
                    updateSendButtonColor();
                    chatAdapter.notifyDataSetChanged();
                    Toast.makeText(this, next ? "iMessage Blue Theme" : "SMS Green Theme", Toast.LENGTH_SHORT).show();
                } else if ("Switch SIM Card".equals(t)) {
                    if (activeSims.size() > 1) {
                        currentSimIndex = (currentSimIndex + 1) % activeSims.size();
                        updateSimButtonLabel();
                    } else {
                        Toast.makeText(this, "Single SIM active", Toast.LENGTH_SHORT).show();
                    }
                } else if ("Pick Contact from Phonebook".equals(t)) {
                    Intent pickIntent = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
                    contactPickerLauncher.launch(pickIntent);
                } else if (!smsList.isEmpty()) {
                    chatAdapter.getSelectedIds().add(smsList.get(smsList.size() - 1).id);
                    promptUsernameAndBackup();
                }
                return true;
            });
            popup.show();
        });

        findViewById(R.id.btnCancelSelect).setOnClickListener(v -> chatAdapter.clearSelection());
        findViewById(R.id.btnBackupSelected).setOnClickListener(v -> promptUsernameAndBackup());

        GradientDrawable avatarBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#A4AAB3"), Color.parseColor("#8E8E93")}
        );
        avatarBg.setShape(GradientDrawable.OVAL);
        tvChatAvatar.setBackground(avatarBg);

        if (isNewChat || targetAddress == null || targetAddress.isEmpty()) {
            tvChatTitle.setText("New Message");
            tvChatAvatar.setText("+");
            layoutRecipientRow.setVisibility(View.VISIBLE);
        } else {
            String title = displayName != null ? displayName : targetAddress;
            tvChatTitle.setText(title + " ›");
            tvChatAvatar.setText(title.substring(0, 1).toUpperCase());
            layoutRecipientRow.setVisibility(View.GONE);
        }

        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvMessages.setLayoutManager(lm);

        chatAdapter = new ChatAdapter(this, smsList, new ChatAdapter.OnMessageActionListener() {
            @Override
            public void onSelectionChanged(int count) {
                if (count > 0) {
                    layoutNormalHeader.setVisibility(View.GONE);
                    layoutSelectionHeader.setVisibility(View.VISIBLE);
                    tvSelectedCount.setText(count + " Selected");
                } else {
                    layoutSelectionHeader.setVisibility(View.GONE);
                    layoutNormalHeader.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onSavePaymentSingle(SmsItem item) {
                chatAdapter.getSelectedIds().clear();
                chatAdapter.getSelectedIds().add(item.id);
                promptUsernameAndBackup();
            }

            @Override
            public void onDeleteMessage(SmsItem item, int position) {
                try {
                    getContentResolver().delete(Uri.parse("content://sms/" + item.id), null, null);
                    smsList.remove(position);
                    chatAdapter.notifyItemRemoved(position);
                    Toast.makeText(ChatActivity.this, "Message deleted", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(ChatActivity.this, "Delete failed", Toast.LENGTH_SHORT).show();
                }
            }
        });
        rvMessages.setAdapter(chatAdapter);

        setupDualSim();
        btnSendSms.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage();
        });

        if (targetAddress != null && !targetAddress.isEmpty()) {
            markThreadAsRead(targetAddress);
            loadChatHistory();
        }
        refreshAiSmartReplies();
    }

    private void updateSendButtonColor() {
        SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
        boolean useBlue = prefs.getBoolean("ios_blue_theme", false);
        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setShape(GradientDrawable.OVAL);
        sendBg.setColor(useBlue ? Color.parseColor("#007AFF") : Color.parseColor("#34C759"));
        btnSendSms.setBackground(sendBg);
    }

    private void showIosContactPosterSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        float density = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding((int) (24 * density), (int) (24 * density), (int) (24 * density), (int) (28 * density));

        String title = (displayName != null && !displayName.isEmpty()) ? displayName : (targetAddress != null ? targetAddress : "Contact");

        TextView tvBigAvatar = new TextView(this);
        tvBigAvatar.setText(title.substring(0, 1).toUpperCase());
        tvBigAvatar.setTextColor(Color.WHITE);
        tvBigAvatar.setTextSize(32f);
        tvBigAvatar.setGravity(Gravity.CENTER);
        GradientDrawable bigCircle = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#0A84FF"), Color.parseColor("#5856D6")}
        );
        bigCircle.setShape(GradientDrawable.OVAL);
        tvBigAvatar.setBackground(bigCircle);
        root.addView(tvBigAvatar, new LinearLayout.LayoutParams((int) (78 * density), (int) (78 * density)));

        TextView tvName = new TextView(this);
        tvName.setText(title);
        tvName.setTextSize(22f);
        tvName.setPadding(0, (int) (12 * density), 0, (int) (2 * density));
        root.addView(tvName);

        TextView tvNum = new TextView(this);
        tvNum.setText(targetAddress != null ? targetAddress : "");
        tvNum.setTextColor(Color.GRAY);
        tvNum.setTextSize(14f);
        tvNum.setPadding(0, 0, 0, (int) (18 * density));
        root.addView(tvNum);

        MaterialButton btnCall = new MaterialButton(this);
        btnCall.setText("📞 Call " + (targetAddress != null ? targetAddress : ""));
        btnCall.setOnClickListener(v -> {
            sheet.dismiss();
            if (targetAddress != null) {
                startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + targetAddress)));
            }
        });
        root.addView(btnCall, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        MaterialButton btnSavePay = new MaterialButton(this);
        btnSavePay.setText("💳 Save Latest SMS to User ID (Web)");
        btnSavePay.setOnClickListener(v -> {
            sheet.dismiss();
            if (!smsList.isEmpty()) {
                chatAdapter.getSelectedIds().add(smsList.get(smsList.size() - 1).id);
                promptUsernameAndBackup();
            }
        });
        root.addView(btnSavePay, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        MaterialButton btnBg = new MaterialButton(this);
        btnBg.setText("🖼️ Change Chat Wallpaper");
        btnBg.setOnClickListener(v -> {
            sheet.dismiss();
            showWallpaperChooserDialog();
        });
        root.addView(btnBg, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        sheet.setContentView(root);
        sheet.show();
    }

    // Combined Offline ML Kit Entity Action Chips + Smart AI Reply Chips
    private void refreshAiSmartReplies() {
        chipGroupReplies.removeAllViews();

        // 1. Extract Entities (Calendar Events, Tracking Numbers, Amounts) from last message
        if (!smsList.isEmpty()) {
            String lastBody = smsList.get(smsList.size() - 1).body;
            SmartAiAssistant.extractActionChips(lastBody, actions -> {
                for (SmartAiAssistant.SmartActionChip act : actions) {
                    Chip actionChip = new Chip(this);
                    actionChip.setText(act.label);
                    actionChip.setChipCornerRadius(40f);
                    actionChip.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if ("CALENDAR".equals(act.type)) {
                            Intent calIntent = new Intent(Intent.ACTION_INSERT)
                                    .setData(CalendarContract.Events.CONTENT_URI)
                                    .putExtra(CalendarContract.Events.TITLE, "SMS Reminder: " + (displayName != null ? displayName : targetAddress))
                                    .putExtra(CalendarContract.Events.DESCRIPTION, act.payload)
                                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, act.timestamp);
                            startActivity(calIntent);
                        } else {
                            ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cb != null) {
                                cb.setPrimaryClip(ClipData.newPlainText(act.type, act.payload));
                                Toast.makeText(this, "Copied: " + act.payload, Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                    chipGroupReplies.addView(actionChip, 0);
                }
            });
        }

        // 2. Generate 3 Offline AI Smart Reply Suggestions
        SmartAiReplyEngine.generateReplies(smsList, suggestions -> {
            for (String text : suggestions) {
                Chip chip = new Chip(this);
                chip.setText("✨ " + text);
                chip.setChipCornerRadius(40f);
                chip.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    etMessageInput.setText(text);
                    sendMessage();
                });
                chipGroupReplies.addView(chip);
            }
        });
    }

    public void showWallpaperChooserDialog() {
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
                    SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
                    switch (which) {
                        case 0:
                            prefs.edit().putString("chat_bg_type", "default").remove("chat_bg_value").apply();
                            applyChatWallpaper();
                            break;
                        case 1:
                            wallpaperPickerLauncher.launch(new String[]{"image/*"});
                            break;
                        case 2:
                            savePresetColor(prefs, "#000000");
                            break;
                        case 3:
                            savePresetColor(prefs, "#0B1426");
                            break;
                        case 4:
                            savePresetColor(prefs, "#EAF4FF");
                            break;
                        case 5:
                            savePresetColor(prefs, "#ECFDF5");
                            break;
                        case 6:
                            savePresetColor(prefs, "#FDF8F2");
                            break;
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void savePresetColor(SharedPreferences prefs, String hex) {
        prefs.edit()
                .putString("chat_bg_type", "color")
                .putString("chat_bg_value", hex)
                .apply();
        applyChatWallpaper();
        Toast.makeText(this, "Background updated", Toast.LENGTH_SHORT).show();
    }

    private void applyChatWallpaper() {
        SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
        String type = prefs.getString("chat_bg_type", "default");
        String val  = prefs.getString("chat_bg_value", "");

        if ("image".equals(type) && !val.isEmpty()) {
            try {
                ivChatWallpaper.setVisibility(View.VISIBLE);
                ivChatWallpaper.setImageURI(Uri.parse(val));
                layoutChatBackdrop.setBackgroundColor(Color.TRANSPARENT);
            } catch (Exception e) {
                ivChatWallpaper.setVisibility(View.GONE);
            }
        } else if ("color".equals(type) && !val.isEmpty()) {
            ivChatWallpaper.setVisibility(View.GONE);
            try {
                layoutChatBackdrop.setBackgroundColor(Color.parseColor(val));
            } catch (Exception ignored) {}
        } else {
            ivChatWallpaper.setVisibility(View.GONE);
            layoutChatBackdrop.setBackgroundColor(Color.TRANSPARENT);
        }
    }

    private void navigateBackSmoothly() {
        if (isTaskRoot()) {
            Intent mainIntent = new Intent(this, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(mainIntent);
        }
        finish();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, android.R.anim.slide_in_left, android.R.anim.slide_out_right);
        } else {
            overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
        }
    }

    private void markThreadAsRead(String address) {
        if (address == null || address.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put(Telephony.Sms.READ, 1);
            cv.put(Telephony.Sms.SEEN, 1);
            getContentResolver().update(
                    Uri.parse("content://sms/inbox"),
                    cv,
                    "address = ? AND read = 0",
                    new String[]{address}
            );

            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(address.hashCode());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private String redactAvailableBalance(String rawSms) {
        if (rawSms == null) return "";
        String cleaned = rawSms.replaceAll(
                "(?is)(?:Avl\\.?|Available|New|Curr\\.?|Current|Closing|Ledger)?\\s*Bal(?:ance)?\\s*(?:available|avl\\.?|is)?\\s*[:\\-]?\\s*(?:LKR|Rs\\.?)?\\s*[0-9,]+(?:\\.[0-9]{1,2})?.*$",
                ""
        ).trim();
        cleaned = cleaned.replaceAll("[\\s.\\-]+$", "");
        return cleaned.replaceAll("\\s{2,}", " ");
    }

    private double extractTransactionAmount(String cleanedSms) {
        if (cleanedSms == null) return 0.0;
        Pattern p = Pattern.compile("(?:LKR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(cleanedSms);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1).replace(",", ""));
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    private void promptUsernameAndBackup() {
        Set<Long> ids = chatAdapter.getSelectedIds();
        if (ids.isEmpty()) return;

        final EditText inputUsername = new EditText(this);
        inputUsername.setHint("Enter User ID (e.g. mahesh34)");
        inputUsername.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        inputUsername.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Save to User Payment History")
                .setMessage("Available balance will be automatically hidden before saving.")
                .setView(inputUsername)
                .setPositiveButton("Save", (dialog, which) -> {
                    String username = inputUsername.getText().toString().trim();
                    if (username.isEmpty()) {
                        Toast.makeText(this, "Enter User ID", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    uploadSelectedToUserHistory(username);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void uploadSelectedToUserHistory(String username) {
        Set<Long> ids = chatAdapter.getSelectedIds();
        if (ids.isEmpty()) return;

        SharedPreferences prefs = getSharedPreferences("smartsms_prefs", MODE_PRIVATE);
        String targetUrl = prefs.getString("backup_url", MainActivity.DEFAULT_BACKUP_URL);
        String apiKey    = prefs.getString("backup_api_key", MainActivity.DEFAULT_API_KEY);

        JSONArray msgArray = new JSONArray();
        try {
            for (SmsItem item : smsList) {
                if (ids.contains(item.id)) {
                    String safeBody = redactAvailableBalance(item.body);
                    double amount = extractTransactionAmount(safeBody);

                    JSONObject obj = new JSONObject();
                    obj.put("sms_id", item.id);
                    obj.put("address", targetAddress);
                    obj.put("contact_name", displayName != null ? displayName : targetAddress);
                    obj.put("direction", item.type == 2 ? "SENT" : "RECEIVED");
                    obj.put("amount", amount);
                    obj.put("body", safeBody);
                    obj.put("timestamp", item.date);
                    msgArray.put(obj);
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Saving to " + username + "...", Toast.LENGTH_SHORT).show();
        chatAdapter.clearSelection();

        new Thread(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("api_key", apiKey);
                payload.put("username", username);
                payload.put("messages", msgArray);

                URL url = new URL(targetUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                runOnUiThread(() -> {
                    if (code == 200) {
                        Toast.makeText(this, "Saved to " + username + " payment history", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Server Error: HTTP " + code, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void setupDualSim() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            SubscriptionManager sm = getSystemService(SubscriptionManager.class);
            if (sm != null && sm.getActiveSubscriptionInfoList() != null) {
                activeSims = sm.getActiveSubscriptionInfoList();
            }
        }
        updateSimButtonLabel();
    }

    private void updateSimButtonLabel() {
        if (!activeSims.isEmpty()) {
            SubscriptionInfo info = activeSims.get(currentSimIndex);
            CharSequence carrier = info.getCarrierName();
            String carrierName = carrier != null ? carrier.toString() : "SIM";
            etMessageInput.setHint("Text Message • " + (info.getSimSlotIndex() + 1) + " " + carrierName);
        } else {
            etMessageInput.setHint("Text Message");
        }
    }

    private void loadChatHistory() {
        smsList.clear();
        Uri uri = Uri.parse("content://sms");
        try (Cursor c = getContentResolver().query(uri,
                new String[]{"_id", "thread_id", "address", "body", "date", "type"},
                "address = ?", new String[]{targetAddress}, "date ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    SmsItem item = new SmsItem();
                    item.id = c.getLong(0);
                    item.threadId = c.getLong(1);
                    item.address = c.getString(2);
                    item.body = c.getString(3);
                    item.date = c.getLong(4);
                    item.type = c.getInt(5);
                    smsList.add(item);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        chatAdapter.notifyDataSetChanged();
        if (!smsList.isEmpty()) {
            rvMessages.scrollToPosition(smsList.size() - 1);
        }
    }

    private void sendMessage() {
        String recipient = layoutRecipientRow.getVisibility() == View.VISIBLE
                ? etRecipient.getText().toString().trim()
                : targetAddress;
        String text = etMessageInput.getText().toString().trim();

        if (recipient == null || recipient.isEmpty() || text.isEmpty()) {
            Toast.makeText(this, "Enter number and message", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            SmsManager smsManager;
            if (!activeSims.isEmpty()) {
                int subId = activeSims.get(currentSimIndex).getSubscriptionId();
                smsManager = SmsManager.getSmsManagerForSubscriptionId(subId);
            } else {
                smsManager = getSystemService(SmsManager.class);
            }

            if (smsManager != null) {
                smsManager.sendMultipartTextMessage(recipient, null, smsManager.divideMessage(text), null, null);
            }

            ContentValues values = new ContentValues();
            values.put(Telephony.Sms.ADDRESS, recipient);
            values.put(Telephony.Sms.BODY, text);
            values.put(Telephony.Sms.DATE, System.currentTimeMillis());
            values.put(Telephony.Sms.READ, 1);
            values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
            getContentResolver().insert(Uri.parse("content://sms/sent"), values);

            targetAddress = recipient;
            String title = (displayName != null && !displayName.isEmpty()) ? displayName : recipient;
            tvChatTitle.setText(title + " ›");
            layoutRecipientRow.setVisibility(View.GONE);
            etMessageInput.setText("");
            loadChatHistory();
            refreshAiSmartReplies();

        } catch (Exception e) {
            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
