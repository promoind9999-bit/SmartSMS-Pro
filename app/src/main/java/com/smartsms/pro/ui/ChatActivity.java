package com.smartsms.pro.ui;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.ChatAdapter;
import com.smartsms.pro.model.SmsItem;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatActivity extends AppCompatActivity {

    // ඔබේ cPanel Server එකේ sms_backup.php URL එක සහ Secret Key එක
    private static final String BACKUP_API_URL = "https://yourdomain.com/sms_backup.php";
    private static final String BACKUP_API_KEY = "SMARTSMS_BACKUP_SECRET_2026";

    private String targetAddress;
    private String displayName;
    private boolean isNewChat;
    private EditText etRecipient, etMessageInput;
    private MaterialButton btnSimSwitch;
    private TextView tvChatTitle, tvChatAvatar, tvSelectedCount;
    private LinearLayout layoutNormalHeader, layoutSelectionHeader;
    private ChipGroup chipGroupReplies;
    private RecyclerView rvMessages;
    private ChatAdapter chatAdapter;
    private final List<SmsItem> smsList = new ArrayList<>();

    private List<SubscriptionInfo> activeSims = new ArrayList<>();
    private int currentSimIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        layoutNormalHeader = findViewById(R.id.layoutNormalHeader);
        layoutSelectionHeader = findViewById(R.id.layoutSelectionHeader);
        tvSelectedCount = findViewById(R.id.tvSelectedCount);
        tvChatTitle = findViewById(R.id.tvChatTitle);
        tvChatAvatar = findViewById(R.id.tvChatAvatar);
        etRecipient = findViewById(R.id.etRecipient);
        etMessageInput = findViewById(R.id.etMessageInput);
        btnSimSwitch = findViewById(R.id.btnSimSwitch);
        chipGroupReplies = findViewById(R.id.chipGroupReplies);
        rvMessages = findViewById(R.id.rvMessages);

        targetAddress = getIntent().getStringExtra("address");
        displayName = getIntent().getStringExtra("name");
        isNewChat = getIntent().getBooleanExtra("is_new", false);

        if (targetAddress == null && getIntent().getData() != null) {
            targetAddress = getIntent().getData().getSchemeSpecificPart();
        }

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        findViewById(R.id.btnCallContact).setOnClickListener(v -> {
            if (targetAddress != null && !targetAddress.isEmpty()) {
                try {
                    startActivity(new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + targetAddress)));
                } catch (SecurityException e) {
                    startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + targetAddress)));
                }
            }
        });

        findViewById(R.id.btnCancelSelect).setOnClickListener(v -> chatAdapter.clearSelection());
        findViewById(R.id.btnBackupSelected).setOnClickListener(v -> promptUsernameAndBackup());
        findViewById(R.id.btnCopySelected).setOnClickListener(v -> copySelectedMessages());

        findViewById(R.id.btnChatMenu).setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            popup.getMenu().add("Save payment to user (Web)");
            popup.getMenu().add("Call " + (targetAddress != null ? targetAddress : ""));
            popup.setOnMenuItemClickListener(item -> {
                if ("Save payment to user (Web)".equals(item.getTitle())) {
                    if (!smsList.isEmpty()) {
                        chatAdapter.getSelectedIds().add(smsList.get(smsList.size() - 1).id);
                        promptUsernameAndBackup();
                    }
                } else if (targetAddress != null) {
                    startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + targetAddress)));
                }
                return true;
            });
            popup.show();
        });

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#D1FAE5"));
        tvChatAvatar.setBackground(circle);
        tvChatAvatar.setTextColor(Color.parseColor("#065F46"));

        if (isNewChat || targetAddress == null || targetAddress.isEmpty()) {
            tvChatTitle.setText("New Message");
            tvChatAvatar.setText("+");
            etRecipient.setVisibility(View.VISIBLE);
        } else {
            String title = displayName != null ? displayName : targetAddress;
            tvChatTitle.setText(title);
            tvChatAvatar.setText(title.substring(0, 1).toUpperCase());
            etRecipient.setVisibility(View.GONE);
        }

        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvMessages.setLayoutManager(lm);

        chatAdapter = new ChatAdapter(this, smsList, count -> {
            if (count > 0) {
                layoutNormalHeader.setVisibility(View.GONE);
                layoutSelectionHeader.setVisibility(View.VISIBLE);
                tvSelectedCount.setText(count + " Selected");
            } else {
                layoutSelectionHeader.setVisibility(View.GONE);
                layoutNormalHeader.setVisibility(View.VISIBLE);
            }
        });
        rvMessages.setAdapter(chatAdapter);

        setupDualSim();

        btnSimSwitch.setOnClickListener(v -> {
            if (activeSims.size() > 1) {
                currentSimIndex = (currentSimIndex + 1) % activeSims.size();
                updateSimButtonLabel();
            } else {
                Toast.makeText(this, "Single SIM active", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.btnSendSms).setOnClickListener(v -> sendMessage());

        if (targetAddress != null && !targetAddress.isEmpty()) {
            loadChatHistory();
        }
        setupSmartReplies();
    }

    // Available Balance කොටස සම්පූර්ණයෙන්ම ඉවත් කිරීම (Account Balance Privacy)
    private String redactAvailableBalance(String rawSms) {
        if (rawSms == null) return "";
        // උදා: "Avl Bal LKR 145,230.50", "Balance: Rs. 50,000.00", "New Bal: Rs.12,450.00" ඉවත් කරයි
        String cleaned = rawSms.replaceAll(
                "(?i)(?:Avl\\.?\\s*Bal|Available\\s*Balance|New\\s*Bal|Curr\\.?\\s*Bal|Bal(?:ance)?)\\s*[:\\-]?\\s*(?:LKR|Rs\\.?)?\\s*[0-9,]+(?:\\.[0-9]{1,2})?.*",
                ""
        ).trim();
        return cleaned.replaceAll("\\s{2,}", " ");
    }

    // Credited / Deposit / Transfer Amount එක පමණක් Extract කිරීම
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
        inputUsername.setHint("Enter Customer Username (e.g. kamal99)");
        inputUsername.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        inputUsername.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Save to User Payment History")
                .setMessage("Available balance will be automatically removed before saving.")
                .setView(inputUsername)
                .setPositiveButton("Upload & Save", (dialog, which) -> {
                    String username = inputUsername.getText().toString().trim();
                    if (username.isEmpty()) {
                        Toast.makeText(this, "Please enter a username!", Toast.LENGTH_SHORT).show();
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
                    obj.put("body", safeBody); // Balance removed!
                    obj.put("timestamp", item.date);
                    msgArray.put(obj);
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Saving to " + username + "'s history...", Toast.LENGTH_SHORT).show();
        chatAdapter.clearSelection();

        new Thread(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("api_key", BACKUP_API_KEY);
                payload.put("username", username);
                payload.put("messages", msgArray);

                URL url = new URL(BACKUP_API_URL);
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
                        Toast.makeText(this, "✅ Saved to " + username + " payment history!", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "❌ Server Error: HTTP " + code, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "❌ Failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void copySelectedMessages() {
        Set<Long> ids = chatAdapter.getSelectedIds();
        StringBuilder sb = new StringBuilder();
        for (SmsItem item : smsList) {
            if (ids.contains(item.id)) {
                sb.append(item.body).append("\n\n");
            }
        }
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cb != null && sb.length() > 0) {
            cb.setPrimaryClip(ClipData.newPlainText("Selected SMS", sb.toString().trim()));
            Toast.makeText(this, "Copied " + ids.size() + " messages", Toast.LENGTH_SHORT).show();
        }
        chatAdapter.clearSelection();
    }

    private void setupSmartReplies() {
        chipGroupReplies.removeAllViews();
        List<String> suggestions = new ArrayList<>(Arrays.asList("Done ⏳", "Okay", "Thanks", "Call me"));
        if (!smsList.isEmpty()) {
            String last = smsList.get(smsList.size() - 1).body.toLowerCase();
            if (last.contains("activate") || last.contains("paid") || last.contains("payment")) {
                suggestions.add(0, "Activated ✅");
            }
        }
        for (String text : suggestions) {
            Chip chip = new Chip(this);
            chip.setText(text);
            chip.setChipCornerRadius(40f);
            chip.setOnClickListener(v -> {
                etMessageInput.setText(text);
                sendMessage();
            });
            chipGroupReplies.addView(chip);
        }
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
            btnSimSwitch.setText((info.getSimSlotIndex() + 1) + ": " + carrierName);
            etMessageInput.setHint((info.getSimSlotIndex() + 1) + " " + carrierName + " • Message");
        } else {
            btnSimSwitch.setText("SIM 1");
            etMessageInput.setHint("Message");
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
        String recipient = etRecipient.getVisibility() == View.VISIBLE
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
            tvChatTitle.setText(recipient);
            etRecipient.setVisibility(View.GONE);
            etMessageInput.setText("");
            loadChatHistory();

        } catch (Exception e) {
            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
