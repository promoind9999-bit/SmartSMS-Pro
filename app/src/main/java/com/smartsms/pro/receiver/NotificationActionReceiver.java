package com.smartsms.pro.receiver;

import android.Manifest;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import com.smartsms.pro.R;
import java.util.List;

public class NotificationActionReceiver extends BroadcastReceiver {

    public static final String ACTION_INLINE_REPLY = "com.smartsms.pro.ACTION_INLINE_REPLY";
    public static final String ACTION_MARK_READ    = "com.smartsms.pro.ACTION_MARK_READ";
    public static final String ACTION_COPY_OTP     = "com.smartsms.pro.ACTION_COPY_OTP";
    public static final String KEY_TEXT_REPLY      = "key_text_reply";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        String address = intent.getStringExtra("address");
        int notifId = intent.getIntExtra("notif_id", 0);
        int subId = intent.getIntExtra("sub_id", -1);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);

        if (ACTION_COPY_OTP.equals(action)) {
            String otp = intent.getStringExtra("otp");
            if (otp != null && !otp.isEmpty()) {
                ClipboardManager cb = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cb != null) {
                    cb.setPrimaryClip(ClipData.newPlainText("OTP", otp));
                    Toast.makeText(context, "OTP " + otp + " copied!", Toast.LENGTH_SHORT).show();
                }
            }
            markAsRead(context, address);
            if (nm != null) nm.cancel(notifId);

        } else if (ACTION_MARK_READ.equals(action)) {
            markAsRead(context, address);
            if (nm != null) nm.cancel(notifId);

        } else if (ACTION_INLINE_REPLY.equals(action)) {
            Bundle remoteInput = RemoteInput.getResultsFromIntent(intent);
            if (remoteInput != null && address != null) {
                CharSequence replySeq = remoteInput.getCharSequence(KEY_TEXT_REPLY);
                if (replySeq != null && replySeq.length() > 0) {
                    String replyText = replySeq.toString().trim();
                    sendSmsFromNotification(context, address, replyText, subId);
                    markAsRead(context, address);

                    // Update notification briefly to show sent confirmation
                    if (nm != null) {
                        NotificationCompat.Builder replied = new NotificationCompat.Builder(context, SmsDeliverReceiver.CHANNEL_ID)
                                .setSmallIcon(R.drawable.ic_sms_logo)
                                .setContentTitle("Replied to " + address)
                                .setContentText(replyText)
                                .setAutoCancel(true);
                        nm.notify(notifId, replied.build());
                        nm.cancel(notifId);
                    }
                }
            }
        }
    }

    private void markAsRead(Context context, String address) {
        if (address == null || address.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put(Telephony.Sms.READ, 1);
            cv.put(Telephony.Sms.SEEN, 1);
            context.getContentResolver().update(
                    Uri.parse("content://sms/inbox"),
                    cv,
                    "address = ? AND read = 0",
                    new String[]{address}
            );
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void sendSmsFromNotification(Context context, String recipient, String text, int subId) {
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

            if (smsManager != null) {
                smsManager.sendMultipartTextMessage(recipient, null, smsManager.divideMessage(text), null, null);

                ContentValues values = new ContentValues();
                values.put(Telephony.Sms.ADDRESS, recipient);
                values.put(Telephony.Sms.BODY, text);
                values.put(Telephony.Sms.DATE, System.currentTimeMillis());
                values.put(Telephony.Sms.READ, 1);
                values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
                context.getContentResolver().insert(Uri.parse("content://sms/sent"), values);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
