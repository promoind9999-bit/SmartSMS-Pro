package com.smartsms.pro.parser;

import com.google.mlkit.nl.smartreply.SmartReply;
import com.google.mlkit.nl.smartreply.SmartReplyGenerator;
import com.google.mlkit.nl.smartreply.SmartReplySuggestion;
import com.google.mlkit.nl.smartreply.SmartReplySuggestionResult;
import com.google.mlkit.nl.smartreply.TextMessage;
import com.smartsms.pro.model.SmsItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SmartAiReplyEngine {

    public interface ReplyCallback {
        void onSuggestionsReady(List<String> suggestions);
    }

    private static final SmartReplyGenerator smartReplyClient = SmartReply.getClient();

    // Generate 3 smart replies from full chat history using Google ML Kit + Sinhala/Singlish AI
    public static void generateReplies(List<SmsItem> history, ReplyCallback callback) {
        if (history == null || history.isEmpty()) {
            callback.onSuggestionsReady(Arrays.asList("Hello 👋", "How can I help?", "Okay"));
            return;
        }

        SmsItem lastMsg = history.get(history.size() - 1);
        String lastText = (lastMsg.body != null) ? lastMsg.body.trim() : "";

        // 1. Check Sinhala / Singlish / Payment Intent Rules First
        List<String> localSmart = detectLocalContextReplies(lastText);
        if (localSmart != null) {
            callback.onSuggestionsReady(localSmart);
            return;
        }

        // 2. Build conversation context (last 6 messages) for Google ML Kit On-Device AI
        List<TextMessage> conversation = new ArrayList<>();
        int startIdx = Math.max(0, history.size() - 6);
        for (int i = startIdx; i < history.size(); i++) {
            SmsItem item = history.get(i);
            String body = (item.body != null) ? item.body : "";
            if (body.isEmpty()) continue;

            if (item.type == 2) {
                conversation.add(TextMessage.createForLocalUser(body, item.date));
            } else {
                String remoteId = (item.address != null && !item.address.isEmpty()) ? item.address : "sender";
                conversation.add(TextMessage.createForRemoteUser(body, item.date, remoteId));
            }
        }

        if (conversation.isEmpty()) {
            callback.onSuggestionsReady(Arrays.asList("Okay", "Thanks", "Call me"));
            return;
        }

        smartReplyClient.suggestReplies(conversation)
                .addOnSuccessListener(result -> {
                    List<String> replies = new ArrayList<>();
                    if (result.getStatus() == SmartReplySuggestionResult.STATUS_SUCCESS) {
                        for (SmartReplySuggestion s : result.getSuggestions()) {
                            replies.add(s.getText());
                            if (replies.size() == 3) break;
                        }
                    }
                    if (replies.isEmpty()) {
                        replies.addAll(Arrays.asList("Okay 👍", "Thank you", "I'll check and let you know"));
                    }
                    callback.onSuggestionsReady(replies);
                })
                .addOnFailureListener(e -> callback.onSuggestionsReady(Arrays.asList("Okay", "Thanks", "Done")));
    }

    // Fast synchronous helper for incoming notifications
    public static List<String> getQuickNotificationReplies(String incomingBody) {
        List<String> local = detectLocalContextReplies(incomingBody);
        if (local != null) return local;
        return Arrays.asList("Okay 👍", "Done ✅", "Call you back");
    }

    private static List<String> detectLocalContextReplies(String text) {
        if (text == null || text.isEmpty()) return null;
        String lower = text.toLowerCase();

        // Payment / Slip / Deposit / Activation queries (Sinhala, Singlish & English)
        if (lower.contains("damma") || lower.contains("දැම්මා") || lower.contains("paid")
                || lower.contains("payment") || lower.contains("active") || lower.contains("activate")
                || lower.contains("slip") || lower.contains("සල්ලි") || lower.contains("deposit")) {
            return Arrays.asList("Activated ✅", "Please send User ID", "Checking now ⏳");
        }

        // Expiry / Date queries
        if (lower.contains("exp") || lower.contains("kawadada") || lower.contains("කවදද")
                || lower.contains("date") || lower.contains("renew")) {
            return Arrays.asList("Send 'userid exp' to check", "Checking your expiry ⏳", "Renewed ✅");
        }

        // Price / Package queries
        if (lower.contains("kiyada") || lower.contains("කීයද") || lower.contains("price")
                || lower.contains("package") || lower.contains("gana") || lower.contains("ගාන")) {
            return Arrays.asList("45E All / 88E & 45E available", "I will send bank details", "Call me for details");
        }

        // Thanks / Confirmation
        if (lower.contains("thanks") || lower.contains("thank you") || lower.contains("ස්තූතියි")
                || lower.contains("hari") || lower.contains("හරි") || lower.contains("ela")) {
            return Arrays.asList("You're welcome! 😊", "Anytime 👍", "Thanks!");
        }

        return null;
    }
}
