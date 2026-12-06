package com.smartsms.pro.model;

public class SmsItem {
    public long id;
    public long threadId;
    public String address;
    public String body;
    public long date;
    public int type; // 1 = Inbox, 2 = Sent
    public int subId;
}
