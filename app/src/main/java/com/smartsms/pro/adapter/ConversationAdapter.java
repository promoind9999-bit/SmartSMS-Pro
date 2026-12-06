package com.smartsms.pro.adapter;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.smartsms.pro.R;
import com.smartsms.pro.model.Conversation;
import java.util.List;
import java.util.Locale;

public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.ViewHolder> {

    public interface OnConversationClick {
        void onClick(Conversation conversation);
    }

    // Google Messages Material Pastel Avatar Palette
    private static final int[] AVATAR_BG_COLORS = {
            Color.parseColor("#D3E3FD"), Color.parseColor("#C4EED0"),
            Color.parseColor("#F9DEDC"), Color.parseColor("#FEEFC3"),
            Color.parseColor("#E8DEF8"), Color.parseColor("#CEEAD6")
    };
    private static final int[] AVATAR_TEXT_COLORS = {
            Color.parseColor("#041E49"), Color.parseColor("#072711"),
            Color.parseColor("#410E0B"), Color.parseColor("#3F2E00"),
            Color.parseColor("#1D192B"), Color.parseColor("#0D652D")
    };

    private final Context context;
    private final List<Conversation> list;
    private final OnConversationClick listener;

    public ConversationAdapter(Context context, List<Conversation> list, OnConversationClick listener) {
        this.context = context;
        this.list = list;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_conversation, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        Conversation c = list.get(position);
        String name = (c.displayName != null && !c.displayName.isEmpty()) ? c.displayName : c.address;

        h.tvSender.setText(name);
        h.tvAvatar.setText(name.length() > 0 ? name.substring(0, 1).toUpperCase() : "#");

        // Dynamic Google-style Circular Avatar Color
        int colorIndex = Math.abs(name.hashCode()) % AVATAR_BG_COLORS.length;
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(AVATAR_BG_COLORS[colorIndex]);
        h.tvAvatar.setBackground(circle);
        h.tvAvatar.setTextColor(AVATAR_TEXT_COLORS[colorIndex]);

        h.tvSnippet.setText(c.snippet);
        h.tvTime.setText(DateUtils.getRelativeTimeSpanString(c.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));

        // Category Pill Badge
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(12f);
        h.tvCategoryBadge.setText(c.category);

        switch (c.category) {
            case "BANKING":
                badgeBg.setColor(Color.parseColor("#E0F2FE"));
                h.tvCategoryBadge.setTextColor(Color.parseColor("#0369A1"));
                break;
            case "OTP":
                badgeBg.setColor(Color.parseColor("#FEF3C7"));
                h.tvCategoryBadge.setTextColor(Color.parseColor("#B45309"));
                break;
            case "PROMO":
                badgeBg.setColor(Color.parseColor("#F3E8FF"));
                h.tvCategoryBadge.setTextColor(Color.parseColor("#7E22CE"));
                break;
            default:
                badgeBg.setColor(Color.parseColor("#E5E7EB"));
                h.tvCategoryBadge.setTextColor(Color.parseColor("#374151"));
                break;
        }
        h.tvCategoryBadge.setBackground(badgeBg);

        // Bank Amount
        if ("BANKING".equals(c.category) && c.bankAmount > 0) {
            h.tvAmountBadge.setVisibility(View.VISIBLE);
            String prefix = c.isCredit ? "+ Rs. " : "- Rs. ";
            h.tvAmountBadge.setText(String.format(Locale.US, "%s%,.2f", prefix, c.bankAmount));
            h.tvAmountBadge.setTextColor(c.isCredit ? Color.parseColor("#16A34A") : Color.parseColor("#DC2626"));
        } else {
            h.tvAmountBadge.setVisibility(View.GONE);
        }

        // 1-Tap OTP Copy
        if ("OTP".equals(c.category) && c.extractedOtp != null) {
            h.btnCopyOtp.setVisibility(View.VISIBLE);
            h.btnCopyOtp.setText("Copy " + c.extractedOtp);
            h.btnCopyOtp.setOnClickListener(v -> {
                ClipboardManager cb = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cb != null) {
                    cb.setPrimaryClip(ClipData.newPlainText("OTP", c.extractedOtp));
                    Toast.makeText(context, "OTP " + c.extractedOtp + " copied!", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            h.btnCopyOtp.setVisibility(View.GONE);
        }

        h.itemView.setOnClickListener(v -> listener.onClick(c));
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvAvatar, tvSender, tvTime, tvSnippet, tvCategoryBadge, tvAmountBadge;
        MaterialButton btnCopyOtp;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvAvatar = itemView.findViewById(R.id.tvAvatar);
            tvSender = itemView.findViewById(R.id.tvSender);
            tvTime = itemView.findViewById(R.id.tvTime);
            tvSnippet = itemView.findViewById(R.id.tvSnippet);
            tvCategoryBadge = itemView.findViewById(R.id.tvCategoryBadge);
            tvAmountBadge = itemView.findViewById(R.id.tvAmountBadge);
            btnCopyOtp = itemView.findViewById(R.id.btnCopyOtp);
        }
    }
}
