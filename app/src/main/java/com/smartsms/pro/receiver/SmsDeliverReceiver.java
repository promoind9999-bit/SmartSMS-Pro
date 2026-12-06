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
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import com.smartsms.pro.R;
import com.smartsms.pro.model.Conversation;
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

    private static final String CHANNEL_ID = "smartsms_inbox_channel";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) {
            return;
        }

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;

        // SMS එක ආපු SIM එකේ subscriptionId එක ලබාගැනීම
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

        // 2. Analyze & Show Notification
        Conversation temp = new Conversation();
        temp.address = sender;
        temp.snippet = body;
        SmartSmsEngine.analyzeConversation(temp);
        showNotification(context, sender, body, temp.extractedOtp);

        // 3. Check Expiry Date Inquiry
        if (isNormalPhoneNumber(sender) && isExpiryQuery(body)) {
            saveLog(context, "Query detected from " + sender + ": " + body + " (subId=" + subId + ")");
            final int finalSubId = subId;
            final PendingResult pendingResult = goAsync();
            new Thread(() -> {
                try {
                    handleExpiryAutoReply(context, sender, body, finalSubId);
                } finally {
                    pendingResult.finish();
                }
            }).start();
        }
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

    private boolean isExpiryQuery(String body) {
        if (body == null) return false;
        String lower = body.trim().toLowerCase();
        if (lower.length() > 60) return false;
        return lower.matches(".*\\b(exp|expiry|expire|expired|date|status)\\b.*");
    }

    private void handleExpiryAutoReply(Context context, String sender, String body, int subId) {
        try {
            SharedPreferences prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
            String apiUrl = prefs.getString("backup_url", MainActivity.DEFAULT_BACKUP_URL);
            String apiKey = prefs.getString("backup_api_key", MainActivity.DEFAULT_API_KEY);

            JSONObject payload = new JSONObject();
            payload.put("api_key", apiKey);
            payload.put("action", "check_expiry");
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
            saveLog(context, "Server HTTP " + code + ": " + respStr);

            if (code == 200) {
                JSONObject res = new JSONObject(respStr);
                if (res.optBoolean("auto_reply", false)) {
                    String replyText = res.optString("reply_text", "");
                    if (!replyText.isEmpty()) {
                        sendAndSaveReplySms(context, sender, replyText, subId);
                    }
                } else {
                    String reason = res.optString("reason", "No match");
                    showNotification(context, "Auto-Reply Skipped", sender + ": " + reason, null);
                }
            } else {
                showNotification(context, "Auto-Reply Server Error", "HTTP " + code, null);
            }
        } catch (Exception e) {
            saveLog(context, "Network Exception: " + e.getMessage());
            showNotification(context, "Auto-Reply Network Error", String.valueOf(e.getMessage()), null);
        }
    }

    private void sendAndSaveReplySms(Context context, String recipient, String replyText, int subId) {
        try {
            SmsManager smsManager = null;

            // 1. SMS එක ආපු SIM එකෙන්ම යැවීමට උත්සාහ කිරීම
            if (subId > 0) {
                smsManager = SmsManager.getSmsManagerForSubscriptionId(subId);
            }

            // 2. subId නැත්නම් Active SIM list එකේ පළමු SIM එක ගැනීම
            if (smsManager == null && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
                if (sm != null) {
                    List<SubscriptionInfo> subs = sm.getActiveSubscriptionInfoList();
                    if (subs != null && !subs.isEmpty()) {
                        smsManager = SmsManager.getSmsManagerForSubscriptionId(subs.get(0).getSubscriptionId());
                    }
                }
            }

            // 3. Fallback default SmsManager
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

            // Sent folder එකට Save කිරීම
            ContentValues sentValues = new ContentValues();
            sentValues.put(Telephony.Sms.ADDRESS, recipient);
            sentValues.put(Telephony.Sms.BODY, replyText);
            sentValues.put(Telephony.Sms.DATE, System.currentTimeMillis());
            sentValues.put(Telephony.Sms.READ, 1);
            sentValues.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
            context.getContentResolver().insert(Uri.parse("content://sms/sent"), sentValues);

            saveLog(context, "✅ Auto-Reply SENT to " + recipient);
            showNotification(context, "✅ Auto-Reply Sent to " + recipient, replyText, null);

        } catch (Exception e) {
            saveLog(context, "❌ SMS Send Exception: " + e.getMessage());
            showNotification(context, "❌ Auto-Reply Send Failed", String.valueOf(e.getMessage()), null);
        }
    }

    private void showNotification(Context context, String sender, String body, String otp) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Incoming Messages", NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(channel);
        }

        Intent openIntent = new Intent(context, ChatActivity.class);
        openIntent.putExtra("address", sender);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context, sender.hashCode(), openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = (otp != null) ? sender + " • OTP: " + otp : sender;

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sms_logo)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        nm.notify((int) System.currentTimeMillis(), builder.build());
    }
}
