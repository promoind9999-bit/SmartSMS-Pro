package com.smartsms.pro.parser;

import com.smartsms.pro.model.Conversation;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SmartSmsEngine {

    private static final Pattern OTP_CODE_PATTERN = Pattern.compile("\\b([0-9]{4,8})\\b");
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(?:LKR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);

    public static void analyzeConversation(Conversation conv) {
        String sender = conv.address != null ? conv.address.toLowerCase() : "";
        String body = conv.snippet != null ? conv.snippet : "";
        String lowerBody = body.toLowerCase();

        // 1. Check for OTP
        if (lowerBody.contains("otp") || lowerBody.contains("verification") ||
            lowerBody.contains("one time password") || lowerBody.contains("security code") ||
            lowerBody.contains("do not share") || lowerBody.contains("pin is")) {

            conv.category = "OTP";
            Matcher m = OTP_CODE_PATTERN.matcher(body);
            while (m.find()) {
                String code = m.group(1);
                if (code != null && !code.startsWith("202")) { // Year ignore
                    conv.extractedOtp = code;
                    break;
                }
            }
            return;
        }

        // 2. Check for Banking / Finance
        boolean isBankSender = sender.contains("bank") || sender.contains("boc") ||
                sender.contains("sampath") || sender.contains("combank") ||
                sender.contains("hnb") || sender.contains("nsb") ||
                sender.contains("seylan") || sender.contains("ndb") ||
                sender.contains("frimi") || sender.contains("genie") ||
                sender.contains("ezcash") || sender.contains("mcash");

        boolean hasTransactionWord = lowerBody.contains("credited") || lowerBody.contains("debited") ||
                lowerBody.contains("withdrawn") || lowerBody.contains("deposited") ||
                lowerBody.contains("ceft") || lowerBody.contains("lankaqr") ||
                lowerBody.contains("avl bal") || lowerBody.contains("balance");

        if (isBankSender || hasTransactionWord) {
            conv.category = "BANKING";
            Matcher amtMatcher = AMOUNT_PATTERN.matcher(body);
            if (amtMatcher.find()) {
                try {
                    conv.bankAmount = Double.parseDouble(amtMatcher.group(1).replace(",", ""));
                } catch (Exception ignored) {}
            }
            if (lowerBody.contains("credited") || lowerBody.contains("received") || lowerBody.contains("deposited")) {
                conv.isCredit = true;
            } else if (lowerBody.contains("debited") || lowerBody.contains("withdrawn") || lowerBody.contains("paid") || lowerBody.contains("purchase")) {
                conv.isCredit = false;
            }
            return;
        }

        // 3. Check for Promotions / Alerts (Alphanumeric non-bank senders)
        if (!sender.matches("^[+]?[0-9\\s-]+$") && sender.matches(".*[a-zA-Z]{2,}.*")) {
            conv.category = "PROMO";
            return;
        }

        // 4. Default Personal Chat
        conv.category = "PERSONAL";
    }
}
