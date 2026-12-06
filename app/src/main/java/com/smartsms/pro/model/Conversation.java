package com.smartsms.pro.model;

public class Conversation {
    public long threadId;
    public String address;
    public String displayName;
    public String photoUri;     // Real Contact Photo URI
    public String snippet;
    public long date;
    public boolean isUnread;
    public int unreadCount;
    public boolean isPinned;    // Pin to Top status
    public String category;     // PERSONAL, BANKING, OTP, PROMO
    public String extractedOtp; // e.g. "482910" or null
    public double bankAmount;   // e.g. 5000.00
    public boolean isCredit;    // true = Credit (+), false = Debit (-)
}
