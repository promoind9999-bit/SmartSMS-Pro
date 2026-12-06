package com.smartsms.pro.adapter;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.CallLog;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.smartsms.pro.R;
import com.smartsms.pro.ui.ChatActivity;
import java.util.List;

public class CallLogAdapter extends RecyclerView.Adapter<CallLogAdapter.ViewHolder> {

    public static class CallRecord {
        public String name;
        public String number;
        public int type;
        public long date;
        public long duration;
    }

    private final Context context;
    private final List<CallRecord> calls;

    public CallLogAdapter(Context context, List<CallRecord> calls) {
        this.context = context;
        this.calls = calls;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_call, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        CallRecord r = calls.get(position);
        String display = (r.name != null && !r.name.isEmpty()) ? r.name : r.number;
        h.tvCallName.setText(display);
        h.tvCallAvatar.setText(display.length() > 0 ? display.substring(0, 1).toUpperCase() : "#");

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#D1FAE5"));
        h.tvCallAvatar.setBackground(circle);
        h.tvCallAvatar.setTextColor(Color.parseColor("#065F46"));

        String arrow;
        int metaColor = Color.parseColor("#6B7280");
        if (r.type == CallLog.Calls.MISSED_TYPE) {
            arrow = "↙ Missed";
            metaColor = Color.parseColor("#DC2626");
        } else if (r.type == CallLog.Calls.OUTGOING_TYPE) {
            arrow = "↗ Outgoing";
        } else {
            arrow = "↙ Incoming";
        }

        CharSequence relTime = DateUtils.getRelativeTimeSpanString(r.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        h.tvCallMeta.setText(arrow + " • " + relTime + " (" + r.duration + "s)");
        h.tvCallMeta.setTextColor(metaColor);

        h.btnQuickCall.setOnClickListener(v -> {
            Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + r.number));
            try {
                context.startActivity(callIntent);
            } catch (SecurityException e) {
                context.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + r.number)));
            }
        });

        h.btnQuickSmsFromCall.setOnClickListener(v -> {
            Intent smsIntent = new Intent(context, ChatActivity.class);
            smsIntent.putExtra("address", r.number);
            smsIntent.putExtra("name", r.name);
            context.startActivity(smsIntent);
        });
    }

    @Override
    public int getItemCount() {
        return calls.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvCallAvatar, tvCallName, tvCallMeta;
        ImageButton btnQuickSmsFromCall, btnQuickCall;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvCallAvatar = itemView.findViewById(R.id.tvCallAvatar);
            tvCallName = itemView.findViewById(R.id.tvCallName);
            tvCallMeta = itemView.findViewById(R.id.tvCallMeta);
            btnQuickSmsFromCall = itemView.findViewById(R.id.btnQuickSmsFromCall);
            btnQuickCall = itemView.findViewById(R.id.btnQuickCall);
        }
    }
}
