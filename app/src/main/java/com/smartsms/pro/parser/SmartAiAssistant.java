package com.smartsms.pro.parser;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import com.google.mlkit.nl.entityextraction.DateTimeEntity;
import com.google.mlkit.nl.entityextraction.Entity;
import com.google.mlkit.nl.entityextraction.EntityAnnotation;
import com.google.mlkit.nl.entityextraction.EntityExtraction;
import com.google.mlkit.nl.entityextraction.EntityExtractionParams;
import com.google.mlkit.nl.entityextraction.EntityExtractor;
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions;
import com.google.mlkit.nl.entityextraction.TrackingNumberEntity;
import com.smartsms.pro.model.Conversation;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SmartAiAssistant {

    public static class SmartActionChip {
        public final String label;
        public final String type; // CALENDAR, COPY_TRACKING, COPY_AMOUNT
        public final String payload;
        public final long timestamp;

        public SmartActionChip(String label, String type, String payload, long timestamp) {
            this.label = label;
            this.type = type;
            this.payload = payload;
            this.timestamp = timestamp;
        }
    }

    public static class AiQueryAnswer {
        public final boolean isAiQuery;
        public final String title;
        public final String answer;
        public final String filterKeyword;

        public AiQueryAnswer(boolean isAiQuery, String title, String answer, String filterKeyword) {
            this.isAiQuery = isAiQuery;
            this.title = title;
            this.answer = answer;
            this.filterKeyword = filterKeyword;
        }
    }

    public interface EntityCallback {
        void onActionsExtracted(List<SmartActionChip> actions);
    }

    private static EntityExtractor entityExtractor;

    private static EntityExtractor getExtractor() {
        if (entityExtractor == null) {
            entityExtractor = EntityExtraction.getClient(
                    new EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build()
            );
            // Silently ensure ~5MB offline model is downloaded in background
            entityExtractor.downloadModelIfNeeded();
        }
        return entityExtractor;
    }

    // 1. OFFLINE AI SCAM & PHISHING DETECTOR
    public static void enhanceConversationWithAi(Conversation conv) {
        if (conv == null || conv.snippet == null) return;
        // Never mark known verified banks/telcos as scam
        if (BrandHelper.detectBrand(conv.address) != null) return;

        if (isScamOrPhishing(conv.address, conv.snippet)) {
            conv.category = "SCAM";
        }
    }

    public static boolean isScamOrPhishing(String sender, String body) {
        if (body == null) return false;
        String lower = body.toLowerCase(Locale.US);

        int riskScore = 0;

        // Suspicious shortened or risky TLDs
        if (lower.matches(".*https?://(bit\\.ly|tinyurl\\.com|cutt\\.ly|rb\\.gy|t\\.co|shorturl).*")) riskScore += 2;
        if (lower.matches(".*https?://[a-z0-9\\-]+\\.(xyz|top|club|vip|tk|ml|ga|cf|icu|loan|win)/?.*")) riskScore += 3;

        // Fake Loan / Lottery / Prize / Urgency traps
        if (lower.contains("instant loan") || lower.contains("cash loan") || lower.contains("loan approved")
                || lower.contains("overdue loan") || lower.contains("ණය") || lower.contains("ලෝන්")) riskScore += 2;

        if (lower.contains("you have won") || lower.contains("lucky winner") || lower.contains("claim your prize")
                || lower.contains("ජයග්‍රහණය") || lower.contains("ත්‍යාග")) riskScore += 3;

        // Bank impersonation from normal 10-digit mobile number
        boolean isMobileSender = sender != null && sender.replaceAll("[\\s\\-+]", "").matches("^[0-9]{9,12}$");
        if (isMobileSender && (lower.contains("account suspended") || lower.contains("kyc update")
                || lower.contains("verify your bank") || lower.contains("atm blocked") || lower.contains("pin"))) {
            riskScore += 3;
        }

        return riskScore >= 3;
    }

    // 2. "ASK YOUR INBOX" — UNLIMITED OFFLINE NATURAL LANGUAGE QUERY ENGINE (English + Sinhala/Singlish)
    public static AiQueryAnswer askInboxAi(Context context, String rawQuery) {
        if (rawQuery == null) return new AiQueryAnswer(false, "", "", "");
        String q = rawQuery.trim().toLowerCase(Locale.US);
        if (q.length() < 3) return new AiQueryAnswer(false, "", "", "");

        boolean looksLikeQuestion = q.startsWith("?") || q.startsWith("ai:") || q.startsWith("ask ")
                || q.contains("how much") || q.contains("total") || q.contains("summary")
                || q.contains("keeyak") || q.contains("කීයක්") || q.contains("මේ මාසේ")
                || q.contains("me mase") || q.contains("this month") || q.contains("today")
                || q.contains("ඊයේ") || q.contains("ada ") || q.contains("අද")
                || q.contains("spent") || q.contains("income") || q.contains("received")
                || q.contains("awada") || q.contains("ආවද") || q.contains("giyada") || q.contains("ගියාද");

        if (!looksLikeQuestion) {
            return new AiQueryAnswer(false, "", "", "");
        }

        // Determine time window (Today / Yesterday / This Month / All Time)
        Calendar cal = Calendar.getInstance();
        long startTime = 0L;
        String periodLabel = "All Time";

        if (q.contains("today") || q.contains("ada") || q.contains("අද")) {
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            startTime = cal.getTimeInMillis();
            periodLabel = "Today";
        } else if (q.contains("yesterday") || q.contains("ඊයේ") || q.contains("iye")) {
            cal.add(Calendar.DAY_OF_YEAR, -1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            startTime = cal.getTimeInMillis();
            periodLabel = "Since Yesterday";
        } else if (q.contains("month") || q.contains("mase") || q.contains("මාසේ")) {
            cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            startTime = cal.getTimeInMillis();
            periodLabel = "This Month";
        }

        // Optional bank/brand filter inside question
        String bankFilter = "";
        if (q.contains("combank") || q.contains("commercial")) bankFilter = "COMBANK";
        else if (q.contains("boc")) bankFilter = "BOC";
        else if (q.contains("peoples") || q.contains("people")) bankFilter = "PeoplesBank";
        else if (q.contains("sampath")) bankFilter = "Sampath";
        else if (q.contains("hnb")) bankFilter = "HNB";
        else if (q.contains("dialog")) bankFilter = "Dialog";

        double totalIn = 0.0;
        double totalOut = 0.0;
        int txCount = 0;
        int otpCount = 0;
        String latestOtp = "";

        Uri uri = Uri.parse("content://sms/inbox");
        String sel = startTime > 0 ? "date >= ?" : null;
        String[] selArgs = startTime > 0 ? new String[]{String.valueOf(startTime)} : null;

        try (Cursor c = context.getContentResolver().query(
                uri,
                new String[]{"address", "body", "date"},
                sel,
                selArgs,
                "date DESC LIMIT 2000")) {

            if (c != null) {
                while (c.moveToNext()) {
                    String addr = c.getString(0);
                    String body = c.getString(1);
                    long date = c.getLong(2);
                    if (addr == null || body == null) continue;

                    if (!bankFilter.isEmpty() && !addr.toLowerCase(Locale.US).contains(bankFilter.toLowerCase(Locale.US))) {
                        continue;
                    }

                    Conversation temp = new Conversation();
                    temp.address = addr;
                    temp.snippet = body;
                    temp.date = date;
                    SmartSmsEngine.analyzeConversation(temp);

                    if ("OTP".equals(temp.category) && temp.extractedOtp != null) {
                        otpCount++;
                        if (latestOtp.isEmpty()) latestOtp = temp.extractedOtp + " (" + addr + ")";
                    }

                    if ("BANKING".equals(temp.category) && temp.bankAmount > 0) {
                        txCount++;
                        if (temp.isCredit) totalIn += temp.bankAmount;
                        else totalOut += temp.bankAmount;
                    }
                }
            }
        } catch (Exception ignored) {}

        // Build Smart AI Response
        if (q.contains("otp")) {
            String title = "✨ AI OTP Summary (" + periodLabel + ")";
            String ans = otpCount > 0
                    ? "Found " + otpCount + " OTPs. Latest OTP: " + latestOtp
                    : "No OTP messages found for " + periodLabel + ".";
            return new AiQueryAnswer(true, title, ans, bankFilter);
        }

        String scope = bankFilter.isEmpty() ? periodLabel : (bankFilter + " • " + periodLabel);
        if (q.contains("spent") || q.contains("debit") || q.contains("out") || q.contains("giyada") || q.contains("ගියාද")) {
            return new AiQueryAnswer(
                    true,
                    "✨ AI Expense Analysis (" + scope + ")",
                    String.format(Locale.US, "Total Spent / Debited: Rs. %,.2f across %d bank alerts.", totalOut, txCount),
                    bankFilter
            );
        }

        if (q.contains("income") || q.contains("credit") || q.contains("received") || q.contains("awada") || q.contains("ආවද")) {
            return new AiQueryAnswer(
                    true,
                    "✨ AI Income Analysis (" + scope + ")",
                    String.format(Locale.US, "Total Received / Credited: Rs. %,.2f across %d bank alerts.", totalIn, txCount),
                    bankFilter
            );
        }

        // General Financial Overview
        String summary = String.format(
                Locale.US,
                "Received (+): Rs. %,.2f\nSpent (-): Rs. %,.2f\nNet Balance Flow: Rs. %,.2f (%d bank SMS)",
                totalIn, totalOut, (totalIn - totalOut), txCount
        );
        return new AiQueryAnswer(true, "✨ Offline AI Inbox Summary (" + scope + ")", summary, bankFilter);
    }

    // 3. OFFLINE ML KIT ENTITY EXTRACTION (Dates -> Calendar, Tracking Numbers, Money)
    public static void extractActionChips(String messageBody, EntityCallback callback) {
        List<SmartActionChip> actions = new ArrayList<>();
        if (messageBody == null || messageBody.trim().isEmpty()) {
            callback.onActionsExtracted(actions);
            return;
        }

        // Instant local regex check for LKR/Rs amounts so it works immediately
        Matcher amtMatcher = Pattern.compile("(?:LKR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE).matcher(messageBody);
        if (amtMatcher.find()) {
            String amt = amtMatcher.group(1);
            actions.add(new SmartActionChip("💰 Copy Rs. " + amt, "COPY_AMOUNT", amt.replace(",", ""), 0));
        }

        // Run Google ML Kit On-Device Entity Extractor
        EntityExtractionParams params = new EntityExtractionParams.Builder(messageBody).build();
        getExtractor().annotate(params)
                .addOnSuccessListener(annotations -> {
                    for (EntityAnnotation ann : annotations) {
                        for (Entity entity : ann.getEntities()) {
                            int type = entity.getType();
                            if (type == Entity.TYPE_DATE_TIME && entity instanceof DateTimeEntity) {
                                DateTimeEntity dt = (DateTimeEntity) entity;
                                long ts = dt.getTimestampMillis();
                                if (ts > System.currentTimeMillis() - 86400000L) {
                                    actions.add(new SmartActionChip("📅 Add Event: " + ann.getAnnotatedText(), "CALENDAR", messageBody, ts));
                                }
                            } else if (type == Entity.TYPE_TRACKING_NUMBER && entity instanceof TrackingNumberEntity) {
                                TrackingNumberEntity tr = (TrackingNumberEntity) entity;
                                actions.add(new SmartActionChip("📦 Track: " + tr.getParcelTrackingNumber(), "COPY_TRACKING", tr.getParcelTrackingNumber(), 0));
                            }
                        }
                    }
                    callback.onActionsExtracted(actions);
                })
                .addOnFailureListener(e -> callback.onActionsExtracted(actions));
    }
}
