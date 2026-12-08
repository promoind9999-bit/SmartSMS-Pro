package com.smartsms.pro.receiver;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;
import com.smartsms.pro.R;
import com.smartsms.pro.model.Conversation;
import com.smartsms.pro.parser.BrandHelper;
import com.smartsms.pro.parser.SmartSmsEngine;
import com.smartsms.pro.ui.ChatActivity;
import com.smartsms.pro.ui.MainActivity;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SmsDeliverReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "smartsms_inbox_channel";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) {
            return;
        }

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;

        int subId = intent.getIntExtra("subscription", -1);
        if (subId == -1) {
            subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1);
        }

        String sender = messages[0].getDisplayOriginatingAddress();
        StringBuilder fullBody = new StringBuilder();
        for (SmsMessage msg : messages) {
            fullBody.append(msg.getMessageBody());
        }
        String body = fullBody.toString();
        long timestamp = messages[0].getTimestampMillis();

        // 1. Save incoming SMS to Android Telephony Inbox
        ContentValues values = new ContentValues();
        values.put(Telephony.Sms.ADDRESS, sender);
        values.put(Telephony.Sms.BODY, body);
        values.put(Telephony.Sms.DATE, timestamp);
        values.put(Telephony.Sms.READ, 0);
        values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);

        try {
            context.getContentResolver().insert(Uri.parse("content://sms/inbox"), values);
        } catch (Exception e) {
            saveLog(context, "Inbox insert error: " + e.getMessage());
        }

        // 2. Analyze SMS & Show Ultra-Smart Notification
        Conversation temp = new Conversation();
        temp.address = sender;
        temp.snippet = body;
        SmartSmsEngine.analyzeConversation(temp);
        showUltraSmartNotification(context, sender, body, timestamp, temp, subId);

        // 3. Forward normal phone number SMS to Server for Auto-Reply
        if (isNormalPhoneNumber(sender) && body != null && !body.trim().isEmpty() && body.trim().length() <= 160) {
            saveLog(context, "Forwarding SMS from " + sender + " (subId=" + subId + ")");
            final int finalSubId = subId;
            final PendingResult pendingResult = goAsync();
            new Thread(() -> {
                try {
                    handleServerAutoReply(context, sender, body.trim(), finalSubId);
                } finally {
                    pendingResult.finish();
                }
            }).start();
        }
    }

    private void showUltraSmartNotification(Context context, String sender, String body, long timestamp, Conversation analyzed, int subId) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Messages", NotificationManager.IMPORTANCE_HIGH
            );
            channel.enableVibration(true);
            nm.createNotificationChannel(channel);
        }

        int notifId = (sender != null) ? sender.hashCode() : (int) System.currentTimeMillis();

        // Resolve Contact Name & Avatar Icon
        String displayName = sender;
        Bitmap avatarBitmap = null;

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try {
                Uri lookupUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(sender));
                try (Cursor c = context.getContentResolver().query(lookupUri,
                        new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI},
                        null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        displayName = c.getString(0);
                        Drawable photoDraw = BrandHelper.loadCircularContactPhoto(context, c.getString(1));
                        if (photoDraw instanceof BitmapDrawable) {
                            avatarBitmap = ((BitmapDrawable) photoDraw).getBitmap();
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        BrandHelper.BrandStyle brand = BrandHelper.detectBrand(sender);
        if (avatarBitmap == null && brand != null) {
            Drawable brandDraw = BrandHelper.createBrandLogoDrawable(context, brand);
            if (brandDraw instanceof BitmapDrawable) {
                avatarBitmap = ((BitmapDrawable) brandDraw).getBitmap();
            }
        }

        Person.Builder personBuilder = new Person.Builder().setName(displayName);
        if (avatarBitmap != null) {
            personBuilder.setIcon(IconCompat.createWithBitmap(avatarBitmap));
        }
        Person senderPerson = personBuilder.build();

        // Open Chat Intent
        Intent openIntent = new Intent(context, ChatActivity.class);
        openIntent.putExtra("address", sender);
        openIntent.putExtra("name", displayName);
        PendingIntent openPending = PendingIntent.getActivity(
                context, notifId, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        // Smart Title Tag (OTP / Banking Amount / Sender)
        String smartSubText = analyzed.category;
        if ("OTP".equals(analyzed.category) && analyzed.extractedOtp != null) {
            smartSubText = "OTP • " + analyzed.extractedOtp;
        } else if ("BANKING".equals(analyzed.category) && analyzed.bankAmount > 0) {
            smartSubText = String.format(Locale.US, "%s Rs. %,.2f", analyzed.isCredit ? "+" : "-", analyzed.bankAmount);
        }

        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Me").build()
        ).addMessage(body, timestamp, senderPerson);

        int accentColor = (brand != null) ? brand.bgColor : Color.parseColor("#007AFF");

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sms_logo)
                .setStyle(style)
                .setSubText(smartSubText)
                .setColor(accentColor)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openPending)
                .setAutoCancel(true);

        if (avatarBitmap != null) {
            builder.setLargeIcon(avatarBitmap);
        }

        // Action 1: 1-Tap Copy OTP (If OTP message)
        if ("OTP".equals(analyzed.category) && analyzed.extractedOtp != null) {
            Intent copyIntent = new Intent(context, NotificationActionReceiver.class);
            copyIntent.setAction(NotificationActionReceiver.ACTION_COPY_OTP);
            copyIntent.putExtra("otp", analyzed.extractedOtp);
            copyIntent.putExtra("address", sender);
            copyIntent.putExtra("notif_id", notifId);
            PendingIntent copyPending = PendingIntent.getBroadcast(
                    context, notifId + 1, copyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE
            );
            builder.addAction(android.R.drawable.ic_menu_save, "Copy " + analyzed.extractedOtp, copyPending);
        }

        // Action 2: Direct Inline Reply (If normal phone number)
        if (isNormalPhoneNumber(sender)) {
            RemoteInput remoteInput = new RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT_REPLY)
                    .setLabel("Reply to " + displayName + "...")
                    .build();

            Intent replyIntent = new Intent(context, NotificationActionReceiver.class);
            replyIntent.setAction(NotificationActionReceiver.ACTION_INLINE_REPLY);
            replyIntent.putExtra("address", sender);
            replyIntent.putExtra("notif_id", notifId);
            replyIntent.putExtra("sub_id", subId);

            PendingIntent replyPending = PendingIntent.getBroadcast(
                    context, notifId + 2, replyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE
            );

            NotificationCompat.Action replyAction = new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send, "Reply", replyPending
            ).addRemoteInput(remoteInput).build();

            builder.addAction(replyAction);
        }

        // Action 3: Mark as Read
        Intent readIntent = new Intent(context, NotificationActionReceiver.class);
        readIntent.setAction(NotificationActionReceiver.ACTION_MARK_READ);
        readIntent.putExtra("address", sender);
        readIntent.putExtra("notif_id", notifId);
        PendingIntent readPending = PendingIntent.getBroadcast(
                context, notifId + 3, readIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE
        );
        builder.addAction(android.R.drawable.ic_menu_view, "Mark Read", readPending);

        nm.notify(notifId, builder.build());
    }

    private void saveLog(Context context, String msg) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        SharedPreferences prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
        String old = prefs.getString("last_autoreply_log", "");
        String updated = "[" + time + "] " + msg + "\n" + old;
        if (updated.length() > 1500) updated = updated.substring(0, 1500);
        prefs.edit().putString("last_autoreply_log", updated).apply();
    }

    private boolean isNormalPhoneNumber(String sender) {
        if (sender == null) return false;
        String clean = sender.replaceAll("[\\s\\-()]", "");
        return clean.matches("^[+]?[0-9]{9,15}$");
    }

    private void handleServerAutoReply(Context context, String sender, String body, int subId) {
        try {
            SharedPreferences prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
            String apiUrl = prefs.getString("backup_url", MainActivity.DEFAULT_BACKUP_URL);
            String apiKey = prefs.getString("backup_api_key", MainActivity.DEFAULT_API_KEY);

            JSONObject payload = new JSONObject();
            payload.put("api_key", apiKey);
            payload.put("action", "incoming_sms");
            payload.put("sender", sender);
            payload.put("body", body);

            URL url = new URL(apiUrl);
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
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            br.close();

            String respStr = sb.toString();
            saveLog(context, "HTTP " + code + ": " + respStr);

            if (code == 200) {
                JSONObject res = new JSONObject(respStr);
                if (res.optBoolean("auto_reply", false)) {
                    String replyText = res.optString("reply_text", "");
                    if (!replyText.isEmpty()) {
                        sendAndSaveReplySms(context, sender, replyText, subId);
                    }
                }
            }
        } catch (Exception e) {
            saveLog(context, "Network Exception: " + e.getMessage());
        }
    }

    private void sendAndSaveReplySms(Context context, String recipient, String replyText, int subId) {
        try {
            SmsManager smsManager = null;

            if (subId > 0) {
                smsManager = SmsManager.getSmsManagerForSubscriptionId(subId);
            }

            if (smsManager == null && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
                if (sm != null) {
                    List<SubscriptionInfo> subs = sm.getActiveSubscriptionInfoList();
                    if (subs != null && !subs.isEmpty()) {
                        smsManager = SmsManager.getSmsManagerForSubscriptionId(subs.get(0).getSubscriptionId());
                    }
                }
            }

            if (smsManager == null) {
                smsManager = context.getSystemService(SmsManager.class);
            }

            if (smsManager == null) {
                saveLog(context, "SmsManager is NULL!");
                return;
            }

            smsManager.sendMultipartTextMessage(
                    recipient, null, smsManager.divideMessage(replyText), null, null
            );

            ContentValues sentValues = new ContentValues();
            sentValues.put(Telephony.Sms.ADDRESS, recipient);
            sentValues.put(Telephony.Sms.BODY, replyText);
            sentValues.put(Telephony.Sms.DATE, System.currentTimeMillis());
            sentValues.put(Telephony.Sms.READ, 1);
            sentValues.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
            context.getContentResolver().insert(Uri.parse("content://sms/sent"), sentValues);

            saveLog(context, "✅ Auto-Reply SENT to " + recipient);

        } catch (Exception e) {
            saveLog(context, "❌ SMS Send Exception: " + e.getMessage());
        }
    }
}
