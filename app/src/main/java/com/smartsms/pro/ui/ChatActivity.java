package com.smartsms.pro.ui;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.ChatAdapter;
import com.smartsms.pro.model.SmsItem;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity {

    private String targetAddress;
    private boolean isNewChat;
    private EditText etRecipient, etMessageInput;
    private MaterialButton btnSimSwitch;
    private RecyclerView rvMessages;
    private ChatAdapter chatAdapter;
    private final List<SmsItem> smsList = new ArrayList<>();

    private List<SubscriptionInfo> activeSims = new ArrayList<>();
    private int currentSimIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        MaterialToolbar toolbar = findViewById(R.id.toolbarChat);
        etRecipient = findViewById(R.id.etRecipient);
        etMessageInput = findViewById(R.id.etMessageInput);
        btnSimSwitch = findViewById(R.id.btnSimSwitch);
        rvMessages = findViewById(R.id.rvMessages);

        targetAddress = getIntent().getStringExtra("address");
        String displayName = getIntent().getStringExtra("name");
        isNewChat = getIntent().getBooleanExtra("is_new", false);

        if (targetAddress == null && getIntent().getData() != null) {
            targetAddress = getIntent().getData().getSchemeSpecificPart();
        }

        toolbar.setNavigationOnClickListener(v -> finish());
        if (isNewChat || targetAddress == null || targetAddress.isEmpty()) {
            toolbar.setTitle("New Message");
            etRecipient.setVisibility(View.VISIBLE);
        } else {
            toolbar.setTitle(displayName != null ? displayName : targetAddress);
            etRecipient.setVisibility(View.GONE);
        }

        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rvMessages.setLayoutManager(lm);
        chatAdapter = new ChatAdapter(this, smsList);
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
            btnSimSwitch.setText("SIM " + (info.getSimSlotIndex() + 1) + (carrier != null ? " (" + carrier + ")" : ""));
        } else {
            btnSimSwitch.setText("SIM 1");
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

            // Save to Sent folder
            ContentValues values = new ContentValues();
            values.put(Telephony.Sms.ADDRESS, recipient);
            values.put(Telephony.Sms.BODY, text);
            values.put(Telephony.Sms.DATE, System.currentTimeMillis());
            values.put(Telephony.Sms.READ, 1);
            values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
            getContentResolver().insert(Uri.parse("content://sms/sent"), values);

            targetAddress = recipient;
            etRecipient.setVisibility(View.GONE);
            etMessageInput.setText("");
            loadChatHistory();

        } catch (Exception e) {
            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
