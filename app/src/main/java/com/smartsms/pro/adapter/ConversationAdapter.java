package com.smartsms.pro.adapter;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.smartsms.pro.R;
import com.smartsms.pro.model.Conversation;
import com.smartsms.pro.parser.BrandHelper;
import java.util.List;
import java.util.Locale;

public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.ViewHolder> {

    public interface OnConversationAction {
        void onClick(Conversation conversation);
        void onTogglePin(Conversation conversation);
        void onArchive(Conversation conversation);
    }

    private final Context context;
    private final List<Conversation> list;
    private final OnConversationAction listener;

    public ConversationAdapter(Context context, List<Conversation> list, OnConversationAction listener) {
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
        h.ivPin.setVisibility(c.isPinned ? View.VISIBLE : View.GONE);

        // Toggle Blue Dot & Bold Typography based on unreadCount
        boolean hasUnread = c.unreadCount > 0;
        h.tvSender.setTypeface(null, hasUnread ? Typeface.BOLD : Typeface.NORMAL);
        h.tvSnippet.setTypeface(null, hasUnread ? Typeface.BOLD : Typeface.NORMAL);

        if (hasUnread) {
            h.viewUnreadDot.setVisibility(View.VISIBLE);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(Color.parseColor("#007AFF"));
            h.viewUnreadDot.setBackground(dot);
        } else {
            h.viewUnreadDot.setVisibility(View.INVISIBLE);
        }

        Drawable contactPhoto = BrandHelper.loadCircularContactPhoto(context, c.photoUri);
        BrandHelper.BrandStyle brand = BrandHelper.detectBrand(c.address);

        if (contactPhoto != null) {
            h.ivAvatar.setVisibility(View.VISIBLE);
            h.tvAvatar.setVisibility(View.GONE);
            h.ivAvatar.setImageDrawable(contactPhoto);
        } else if (brand != null) {
            h.ivAvatar.setVisibility(View.VISIBLE);
            h.tvAvatar.setVisibility(View.GONE);
            h.ivAvatar.setImageDrawable(BrandHelper.createBrandLogoDrawable(context, brand));
        } else {
            h.ivAvatar.setVisibility(View.GONE);
            h.tvAvatar.setVisibility(View.VISIBLE);
            h.tvAvatar.setText(name.length() > 0 ? name.substring(0, 1).toUpperCase() : "#");
            GradientDrawable circle = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.parseColor("#A4AAB3"), Color.parseColor("#8E8E93")}
            );
            circle.setShape(GradientDrawable.OVAL);
            h.tvAvatar.setBackground(circle);
        }

        h.tvSnippet.setText(c.snippet);
        CharSequence rel = DateUtils.getRelativeTimeSpanString(c.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        h.tvTime.setText(rel + " ›");

        boolean hasAmount = "BANKING".equals(c.category) && c.bankAmount > 0;
        boolean hasOtp = "OTP".equals(c.category) && c.extractedOtp != null;
        h.layoutSmartStrip.setVisibility((hasAmount || hasOtp) ? View.VISIBLE : View.GONE);

        if (hasAmount) {
            h.tvAmountBadge.setVisibility(View.VISIBLE);
            String prefix = c.isCredit ? "+ Rs. " : "- Rs. ";
            h.tvAmountBadge.setText(String.format(Locale.US, "%s%,.2f", prefix, c.bankAmount));
            h.tvAmountBadge.setTextColor(c.isCredit ? Color.parseColor("#34C759") : Color.parseColor("#FF3B30"));
        } else {
            h.tvAmountBadge.setVisibility(View.GONE);
        }

        if (hasOtp) {
            h.btnCopyOtp.setVisibility(View.VISIBLE);
            h.btnCopyOtp.setText("Copy " + c.extractedOtp);
            h.btnCopyOtp.setOnClickListener(v -> {
                ClipboardManager cb = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cb != null) {
                    cb.setPrimaryClip(ClipData.newPlainText("OTP", c.extractedOtp));
                    Toast.makeText(context, "OTP " + c.extractedOtp + " copied", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            h.btnCopyOtp.setVisibility(View.GONE);
        }

        h.itemView.setOnClickListener(v -> listener.onClick(c));

        h.itemView.setOnLongClickListener(v -> {
            PopupMenu popup = new PopupMenu(context, v);
            popup.getMenu().add(c.isPinned ? "Unpin" : "Pin");
            popup.getMenu().add("Hide / Archive");
            popup.setOnMenuItemClickListener(item -> {
                if (item.getTitle().toString().contains("Pin") || item.getTitle().toString().contains("Unpin")) {
                    listener.onTogglePin(c);
                } else {
                    listener.onArchive(c);
                }
                return true;
            });
            popup.show();
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        View viewUnreadDot, layoutSmartStrip;
        TextView tvAvatar, tvSender, tvTime, tvSnippet, tvAmountBadge;
        ImageView ivAvatar, ivPin;
        MaterialButton btnCopyOtp;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            viewUnreadDot = itemView.findViewById(R.id.viewUnreadDot);
            layoutSmartStrip = itemView.findViewById(R.id.layoutSmartStrip);
            tvAvatar = itemView.findViewById(R.id.tvAvatar);
            ivAvatar = itemView.findViewById(R.id.ivAvatar);
            ivPin = itemView.findViewById(R.id.ivPin);
            tvSender = itemView.findViewById(R.id.tvSender);
            tvTime = itemView.findViewById(R.id.tvTime);
            tvSnippet = itemView.findViewById(R.id.tvSnippet);
            tvAmountBadge = itemView.findViewById(R.id.tvAmountBadge);
            btnCopyOtp = itemView.findViewById(R.id.btnCopyOtp);
        }
    }
}
