package com.smartsms.pro.adapter;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.smartsms.pro.R;
import com.smartsms.pro.model.SmsItem;
import java.util.List;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    private final Context context;
    private final List<SmsItem> messages;

    public ChatAdapter(Context context, List<SmsItem> messages) {
        this.context = context;
        this.messages = messages;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_message, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        SmsItem item = messages.get(position);
        boolean isSent = (item.type == 2);

        h.container.setGravity(isSent ? Gravity.END : Gravity.START);
        h.bubbleBox.setBackgroundResource(isSent ? R.drawable.bg_bubble_sent : R.drawable.bg_bubble_received);

        if (isSent) {
            h.tvBody.setTextColor(Color.WHITE);
            h.tvBody.setLinkTextColor(Color.parseColor("#D3E3FD"));
            h.tvMeta.setTextColor(Color.parseColor("#D3E3FD"));
        } else {
            int onSurface = resolveThemeColor(com.google.android.material.R.attr.colorOnSurface);
            int onSurfaceVariant = resolveThemeColor(com.google.android.material.R.attr.colorOnSurfaceVariant);
            h.tvBody.setTextColor(onSurface);
            h.tvBody.setLinkTextColor(Color.parseColor("#0B57D0"));
            h.tvMeta.setTextColor(onSurfaceVariant);
        }

        h.tvBody.setText(item.body);
        String timeStr = DateFormat.format("MMM dd, hh:mm a", item.date).toString();
        h.tvMeta.setText(timeStr);
    }

    private int resolveThemeColor(int attr) {
        TypedArray a = context.obtainStyledAttributes(new int[]{attr});
        int color = a.getColor(0, Color.BLACK);
        a.recycle();
        return color;
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        LinearLayout container, bubbleBox;
        TextView tvBody, tvMeta;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            container = itemView.findViewById(R.id.layoutBubbleContainer);
            bubbleBox = itemView.findViewById(R.id.bubbleBox);
            tvBody = itemView.findViewById(R.id.tvMessageBody);
            tvMeta = itemView.findViewById(R.id.tvMessageMeta);
        }
    }
}
