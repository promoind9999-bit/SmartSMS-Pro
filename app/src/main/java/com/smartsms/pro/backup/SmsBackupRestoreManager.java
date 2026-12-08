package com.smartsms.pro.backup;

import android.app.role.RoleManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import com.smartsms.pro.ui.MainActivity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class SmsBackupRestoreManager {

    public interface ProgressCallback {
        void onProgress(int current, int total, String status);
        void onComplete(boolean success, String summary);
    }

    private static final int BATCH_SIZE = 500;
    private static final int MAX_RETRIES = 3;

    // 1. AES-256 ENCRYPTED FULL BACKUP IN CHUNKS OF 500
    public static void startFullBackup(Context context, String vaultPassword, AtomicBoolean cancelFlag, ProgressCallback callback) {
        Handler mainHandler = new Handler(Looper.getMainLooper());

        new Thread(() -> {
            final SmsCryptoHelper crypto;
            try {
                mainHandler.post(() -> callback.onProgress(0, 100, "Initializing AES-256 encryption key..."));
                crypto = new SmsCryptoHelper(vaultPassword);
            } catch (Exception e) {
                final String err = e.getMessage();
                mainHandler.post(() -> callback.onComplete(false, "Encryption setup failed: " + err));
                return;
            }

            SharedPreferences prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
            String apiUrl = prefs.getString("backup_url", MainActivity.DEFAULT_BACKUP_URL);
            String apiKey = prefs.getString("backup_api_key", MainActivity.DEFAULT_API_KEY);

            Uri smsUri = Uri.parse("content://sms");
            int totalSms = 0;

            try (Cursor countCursor = context.getContentResolver().query(smsUri, new String[]{"_id"}, null, null, null)) {
                if (countCursor != null) totalSms = countCursor.getCount();
            } catch (Exception e) {
                final String errMsg = e.getMessage();
                mainHandler.post(() -> callback.onComplete(false, "Cannot read SMS: " + errMsg));
                return;
            }

            if (totalSms == 0) {
                mainHandler.post(() -> callback.onComplete(true, "No SMS messages on device to backup."));
                return;
            }

            final int finalTotal = totalSms;
            mainHandler.post(() -> callback.onProgress(0, finalTotal, "Encrypting & uploading " + finalTotal + " messages..."));

            long lastId = 0;
            int processed = 0;
            int totalNewlyInserted = 0;

            while (!cancelFlag.get()) {
                JSONArray batchArray = new JSONArray();
                long maxIdInBatch = lastId;
                int rowsRead = 0;

                try (Cursor c = context.getContentResolver().query(
                        smsUri,
                        new String[]{"_id", "address", "body", "date", "type", "read"},
                        "_id > ?",
                        new String[]{String.valueOf(lastId)},
                        "_id ASC LIMIT " + BATCH_SIZE)) {

                    if (c != null) {
                        while (c.moveToNext()) {
                            long id = c.getLong(0);
                            String addr = c.getString(1);
                            String body = c.getString(2);
                            long date = c.getLong(3);
                            int type = c.getInt(4);
                            int read = c.getInt(5);

                            if (id > maxIdInBatch) maxIdInBatch = id;
                            rowsRead++;

                            if (addr != null && !addr.trim().isEmpty() && date > 0) {
                                String rawBody = (body != null) ? body : "";
                                String encryptedBody = crypto.encrypt(rawBody);

                                JSONObject obj = new JSONObject();
                                obj.put("address", addr.trim());
                                obj.put("body", encryptedBody);
                                obj.put("plain_len", rawBody.length());
                                obj.put("date", date);
                                obj.put("type", type);
                                obj.put("read", read);
                                obj.put("is_encrypted", 1);
                                batchArray.put(obj);
                            }
                        }
                    }
                } catch (Exception e) {
                    final int doneAtError = processed;
                    final String errMsg = e.getMessage();
                    mainHandler.post(() -> callback.onComplete(false, "Read/Encrypt error at " + doneAtError + ": " + errMsg));
                    return;
                }

                if (rowsRead == 0) break;

                boolean uploaded = false;
                String lastError = "";
                for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
                    if (cancelFlag.get()) break;
                    try {
                        JSONObject payload = new JSONObject();
                        payload.put("api_key", apiKey);
                        payload.put("action", "backup_batch");
                        payload.put("items", batchArray);

                        JSONObject resp = postJson(apiUrl, payload);
                        if ("success".equals(resp.optString("status"))) {
                            totalNewlyInserted += resp.optInt("inserted", 0);
                            uploaded = true;
                            break;
                        } else {
                            lastError = resp.optString("message", "Server error");
                        }
                    } catch (Exception e) {
                        lastError = e.getMessage();
                        try { Thread.sleep(1500L * attempt); } catch (InterruptedException ignored) {}
                    }
                }

                if (cancelFlag.get()) {
                    final int doneAtCancel = processed;
                    mainHandler.post(() -> callback.onComplete(false, "Backup cancelled at " + doneAtCancel + " / " + finalTotal + " (Safe to resume anytime)."));
                    return;
                }

                if (!uploaded) {
                    final String err = lastError;
                    final int doneSoFar = processed;
                    mainHandler.post(() -> callback.onComplete(false, "Stopped at " + doneSoFar + "/" + finalTotal + ": " + err + "\n(Already uploaded messages are safe. Tap Backup again to resume.)"));
                    return;
                }

                lastId = maxIdInBatch;
                processed += rowsRead;
                final int currentProgress = Math.min(processed, finalTotal);
                mainHandler.post(() -> callback.onProgress(currentProgress, finalTotal, "Encrypted & Backed up " + currentProgress + " / " + finalTotal + " SMS..."));
            }

            final int finalInserted = totalNewlyInserted;
            final int finalProcessed = processed;
            mainHandler.post(() -> callback.onComplete(true, "✅ AES-256 Encrypted Backup Complete!\nChecked: " + finalProcessed + " SMS\nNewly Saved to Vault: " + finalInserted + " SMS"));
        }).start();
    }

    // 2. 100% SAFE DECRYPTED ZERO-DUPLICATE RESTORE
    public static void startFullRestore(Context context, String vaultPassword, AtomicBoolean cancelFlag, ProgressCallback callback) {
        Handler mainHandler = new Handler(Looper.getMainLooper());

        if (!isDefaultSmsApp(context)) {
            mainHandler.post(() -> callback.onComplete(false, "Please tap 'Set Default SMS' first! Android only allows the Default SMS App to restore messages."));
            return;
        }

        new Thread(() -> {
            final SmsCryptoHelper crypto;
            try {
                mainHandler.post(() -> callback.onProgress(0, 100, "Deriving AES-256 decryption key..."));
                crypto = new SmsCryptoHelper(vaultPassword);
            } catch (Exception e) {
                final String err = e.getMessage();
                mainHandler.post(() -> callback.onComplete(false, "Decryption setup failed: " + err));
                return;
            }

            SharedPreferences prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
            String apiUrl = prefs.getString("backup_url", MainActivity.DEFAULT_BACKUP_URL);
            String apiKey = prefs.getString("backup_api_key", MainActivity.DEFAULT_API_KEY);

            mainHandler.post(() -> callback.onProgress(0, 100, "Checking server vault count..."));

            int totalOnServer = 0;
            try {
                JSONObject infoReq = new JSONObject();
                infoReq.put("api_key", apiKey);
                infoReq.put("action", "restore_info");
                JSONObject infoResp = postJson(apiUrl, infoReq);
                totalOnServer = infoResp.optInt("total", 0);
            } catch (Exception e) {
                final String errMsg = e.getMessage();
                mainHandler.post(() -> callback.onComplete(false, "Cannot connect to server: " + errMsg));
                return;
            }

            if (totalOnServer == 0) {
                mainHandler.post(() -> callback.onComplete(false, "No backed-up SMS found in web vault."));
                return;
            }

            final int finalTotal = totalOnServer;
            mainHandler.post(() -> callback.onProgress(0, finalTotal, "Indexing existing phone SMS to prevent duplicates..."));

            Set<String> existingKeys = new HashSet<>();
            Uri smsUri = Uri.parse("content://sms");
            try (Cursor c = context.getContentResolver().query(smsUri, new String[]{"address", "date", "type"}, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String a = c.getString(0);
                        long d = c.getLong(1);
                        int t = c.getInt(2);
                        if (a != null) {
                            existingKeys.add(a.trim() + "|" + d + "|" + t);
                        }
                    }
                }
            } catch (Exception ignored) {}

            long lastServerId = 0;
            int downloaded = 0;
            int restoredCount = 0;
            int skippedDuplicates = 0;

            while (!cancelFlag.get()) {
                JSONArray items = null;
                String lastError = "";

                for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
                    if (cancelFlag.get()) break;
                    try {
                        JSONObject batchReq = new JSONObject();
                        batchReq.put("api_key", apiKey);
                        batchReq.put("action", "restore_batch");
                        batchReq.put("last_id", lastServerId);
                        batchReq.put("limit", BATCH_SIZE);

                        JSONObject batchResp = postJson(apiUrl, batchReq);
                        if ("success".equals(batchResp.optString("status"))) {
                            items = batchResp.optJSONArray("items");
                            break;
                        } else {
                            lastError = batchResp.optString("message", "Server error");
                        }
                    } catch (Exception e) {
                        lastError = e.getMessage();
                        try { Thread.sleep(1500L * attempt); } catch (InterruptedException ignored) {}
                    }
                }

                if (cancelFlag.get()) {
                    final int restoredAtCancel = restoredCount;
                    mainHandler.post(() -> callback.onComplete(false, "Restore cancelled. Restored " + restoredAtCancel + " SMS so far."));
                    return;
                }

                if (items == null) {
                    final String err = lastError;
                    final int restoredAtErr = restoredCount;
                    mainHandler.post(() -> callback.onComplete(false, "Network interrupted: " + err + "\nRestored " + restoredAtErr + " SMS safely."));
                    return;
                }

                if (items.length() == 0) break;

                List<ContentValues> toInsert = new ArrayList<>();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject obj = items.optJSONObject(i);
                    if (obj == null) continue;

                    long rowId = obj.optLong("id", 0);
                    if (rowId > lastServerId) lastServerId = rowId;

                    String addr = obj.optString("address", "").trim();
                    String storedBody = obj.optString("body", "");
                    long date   = obj.optLong("sms_date", 0);
                    int type    = obj.optInt("sms_type", 1);
                    int isRead  = obj.optInt("is_read", 1);

                    if (addr.isEmpty() || date <= 0) continue;

                    String decryptedBody;
                    try {
                        decryptedBody = crypto.decrypt(storedBody);
                    } catch (Exception decryptEx) {
                        final int restoredBeforeFail = restoredCount;
                        mainHandler.post(() -> callback.onComplete(false,
                                "❌ Wrong Vault Password! Decryption failed.\nNo corrupted messages were added. (Restored so far: " + restoredBeforeFail + ")"));
                        return;
                    }

                    String key = addr + "|" + date + "|" + type;
                    if (existingKeys.contains(key)) {
                        skippedDuplicates++;
                        continue;
                    }

                    existingKeys.add(key);
                    ContentValues cv = new ContentValues();
                    cv.put(Telephony.Sms.ADDRESS, addr);
                    cv.put(Telephony.Sms.BODY, decryptedBody);
                    cv.put(Telephony.Sms.DATE, date);
                    cv.put(Telephony.Sms.DATE_SENT, date);
                    cv.put(Telephony.Sms.TYPE, type);
                    cv.put(Telephony.Sms.READ, isRead);
                    cv.put(Telephony.Sms.SEEN, 1);
                    toInsert.add(cv);
                }

                if (!toInsert.isEmpty()) {
                    ContentValues[] bulkArray = toInsert.toArray(new ContentValues[0]);
                    int insertedNow = context.getContentResolver().bulkInsert(smsUri, bulkArray);
                    restoredCount += Math.max(insertedNow, 0);
                }

                downloaded += items.length();
                final int curr = Math.min(downloaded, finalTotal);
                final int restNow = restoredCount;
                mainHandler.post(() -> callback.onProgress(curr, finalTotal, "Decrypting & Restoring " + curr + " / " + finalTotal + " (Added: " + restNow + ")..."));
            }

            context.getContentResolver().notifyChange(smsUri, null);
            final int fRestored = restoredCount;
            final int fSkipped = skippedDuplicates;
            mainHandler.post(() -> callback.onComplete(true, "✅ 100% Safe Decrypted Restore Complete!\nRestored: " + fRestored + " SMS\nDuplicates Skipped: " + fSkipped + " SMS"));
        }).start();
    }

    private static boolean isDefaultSmsApp(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager rm = context.getSystemService(RoleManager.class);
            return rm != null && rm.isRoleHeld(RoleManager.ROLE_SMS);
        }
        return context.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(context));
    }

    private static JSONObject postJson(String urlStr, JSONObject payload) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream(),
                StandardCharsets.UTF_8
        ));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            sb.append(line);
        }
        br.close();
        return new JSONObject(sb.toString());
    }
}
