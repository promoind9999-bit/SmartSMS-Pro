package com.smartsms.pro.adapter;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.smartsms.pro.R;
import com.smartsms.pro.model.SmsItem;
import com.smartsms.pro.ui.IosBubbleDrawable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    public interface OnMessageActionListener {
        void onSelectionChanged(int count);
        void onSavePaymentSingle(SmsItem item);
        void onDeleteMessage(SmsItem item, int position);
    }

    private final Context context;
    private final List<SmsItem> messages;
    private final Set<Long> selectedIds = new HashSet<>();
    private final OnMessageActionListener actionListener;
    private final SharedPreferences prefs;
    private int lastAnimatedPos = -1;

    public ChatAdapter(Context context, List<SmsItem> messages, OnMessageActionListener listener) {
        this.context = context;
        this.messages = messages;
        this.actionListener = listener;
        this.prefs = context.getSharedPreferences("smartsms_prefs", Context.MODE_PRIVATE);
    }

    public Set<Long> getSelectedIds() {
        return selectedIds;
    }

    public void clearSelection() {
        selectedIds.clear();
        notifyDataSetChanged();
        actionListener.onSelectionChanged(0);
    }

    private void toggleSelection(long id) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
        } else {
            selectedIds.add(id);
        }
        notifyDataSetChanged();
        actionListener.onSelectionChanged(selectedIds.size());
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
        boolean isSelected = selectedIds.contains(item.id);
        float density = context.getResources().getDisplayMetrics().density;

        h.rowWrapper.setBackgroundColor(isSelected ? Color.parseColor("#26007AFF") : Color.TRANSPARENT);

        // iOS Centered Timestamp Header
        if (position == 0 || (item.date - messages.get(position - 1).date) > 3600000L) {
            h.tvDateHeader.setVisibility(View.VISIBLE);
            h.tvDateHeader.setText(DateFormat.format("EEE, d MMM  h:mm a", item.date));
        } else {
            h.tvDateHeader.setVisibility(View.GONE);
        }

        // Tapback Reaction Badge
        String reaction = prefs.getString("tapback_" + item.id, "");
        if (!reaction.isEmpty()) {
            h.tvTapbackBadge.setVisibility(View.VISIBLE);
            h.tvTapbackBadge.setText(reaction);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(24 * density);
            badgeBg.setColor(Color.parseColor("#3A3A3C"));
            badgeBg.setStroke((int) (1.5f * density), Color.WHITE);
            h.tvTapbackBadge.setBackground(badgeBg);
        } else {
            h.tvTapbackBadge.setVisibility(View.GONE);
        }

        boolean isLastInGroup = (position == messages.size() - 1)
                || (messages.get(position + 1).type != item.type)
                || ((messages.get(position + 1).date - item.date) > 180000L);

        boolean isDark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;

        h.container.setGravity(isSent ? Gravity.END : Gravity.START);

        int padSide = (int) (14 * density);
        int padTailSide = (int) (20 * density);
        int padVert = (int) (8 * density);

        if (isSent) {
            // Dynamic Gradient: iMessage Blue (#007AFF -> #005CE6) OR Classic SMS Green (#34C759 -> #28B44B)
            boolean useBlueTheme = prefs.getBoolean("ios_blue_theme", false);
            int topColor = useBlueTheme ? Color.parseColor("#0A84FF") : Color.parseColor("#34C759");
            int botColor = useBlueTheme ? Color.parseColor("#0066CC") : Color.parseColor("#24A148");

            h.bubbleBox.setBackground(new IosBubbleDrawable(topColor, botColor, true, isLastInGroup, density));
            h.bubbleBox.setPadding(padSide, padVert, padTailSide, padVert);
            h.tvBody.setTextColor(Color.WHITE);
            h.tvBody.setLinkTextColor(Color.WHITE);
        } else {
            int bubbleColor = isDark ? Color.parseColor("#262629") : Color.parseColor("#E9E9EB");
            h.bubbleBox.setBackground(new IosBubbleDrawable(bubbleColor, bubbleColor, false, isLastInGroup, density));
            h.bubbleBox.setPadding(padTailSide, padVert, padSide, padVert);
            h.tvBody.setTextColor(isDark ? Color.WHITE : Color.BLACK);
            h.tvBody.setLinkTextColor(Color.parseColor("#007AFF"));
        }

        if (isSent && position == messages.size() - 1) {
            h.tvDeliveredStatus.setVisibility(View.VISIBLE);
        } else {
            h.tvDeliveredStatus.setVisibility(View.GONE);
        }

        h.tvBody.setText(item.body);

        // Smooth iOS Spring Pop-in Animation for newly added message
        if (position > lastAnimatedPos && position == messages.size() - 1) {
            lastAnimatedPos = position;
            h.bubbleBox.setScaleX(0.92f);
            h.bubbleBox.setScaleY(0.92f);
            h.bubbleBox.setAlpha(0.7f);
            h.bubbleBox.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        View.OnLongClickListener longClick = v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (!selectedIds.isEmpty()) {
                toggleSelection(item.id);
            } else {
                showIosTapbackDialog(item, h.getAdapterPosition());
            }
            return true;
        };

        View.OnClickListener click = v -> {
            if (!selectedIds.isEmpty()) {
                toggleSelection(item.id);
            }
        };

        h.rowWrapper.setOnLongClickListener(longClick);
        h.bubbleBox.setOnLongClickListener(longClick);
        h.rowWrapper.setOnClickListener(click);
        h.bubbleBox.setOnClickListener(click);
    }

    // iOS Tapback Reactions & Floating Context Menu
    private void showIosTapbackDialog(SmsItem item, int pos) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setDimAmount(0.65f);
        }

        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding((int) (24 * density), (int) (24 * density), (int) (24 * density), (int) (24 * density));

        // 1. iOS Tapback Emoji Pill
        LinearLayout tapbackBar = new LinearLayout(context);
        tapbackBar.setOrientation(LinearLayout.HORIZONTAL);
        tapbackBar.setPadding((int) (12 * density), (int) (8 * density), (int) (12 * density), (int) (8 * density));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(30 * density);
        pillBg.setColor(Color.parseColor("#2C2C2E"));
        tapbackBar.setBackground(pillBg);

        String[] emojis = {"❤️", "👍", "👎", "😂", "‼️", "❓"};
        String currentReaction = prefs.getString("tapback_" + item.id, "");

        for (String emoji : emojis) {
            TextView tvEmoji = new TextView(context);
            tvEmoji.setText(emoji);
            tvEmoji.setTextSize(22f);
            tvEmoji.setPadding((int) (10 * density), (int) (4 * density), (int) (10 * density), (int) (4 * density));
            if (emoji.equals(currentReaction)) {
                GradientDrawable selBg = new GradientDrawable();
                selBg.setShape(GradientDrawable.OVAL);
                selBg.setColor(Color.parseColor("#007AFF"));
                tvEmoji.setBackground(selBg);
            }
            tvEmoji.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (emoji.equals(currentReaction)) {
                    prefs.edit().remove("tapback_" + item.id).apply();
                } else {
                    prefs.edit().putString("tapback_" + item.id, emoji).apply();
                }
                notifyDataSetChanged();
                dialog.dismiss();
            });
            tapbackBar.addView(tvEmoji);
        }
        root.addView(tapbackBar);

        // 2. Preview Bubble
        TextView tvPreview = new TextView(context);
        tvPreview.setText(item.body);
        tvPreview.setTextColor(Color.WHITE);
        tvPreview.setTextSize(14f);
        tvPreview.setMaxLines(4);
        tvPreview.setPadding((int) (16 * density), (int) (12 * density), (int) (16 * density), (int) (12 * density));
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setCornerRadius(16 * density);
        prevBg.setColor(Color.parseColor("#1C1C1E"));
        tvPreview.setBackground(prevBg);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prevLp.topMargin = (int) (12 * density);
        prevLp.bottomMargin = (int) (12 * density);
        tvPreview.setLayoutParams(prevLp);
        root.addView(tvPreview);

        // 3. Floating iOS Action Menu
        LinearLayout menuCard = new LinearLayout(context);
        menuCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable menuBg = new GradientDrawable();
        menuBg.setCornerRadius(14 * density);
        menuBg.setColor(Color.parseColor("#2C2C2E"));
        menuCard.setBackground(menuBg);

        addIosMenuRow(menuCard, "Copy Message", Color.WHITE, density, () -> {
            ClipboardManager cb = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cb != null) {
                cb.setPrimaryClip(ClipData.newPlainText("SMS", item.body));
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show();
            }
            dialog.dismiss();
        });

        addIosMenuRow(menuCard, "Save Payment to User ID (Web)", Color.parseColor("#34C759"), density, () -> {
            dialog.dismiss();
            actionListener.onSavePaymentSingle(item);
        });

        addIosMenuRow(menuCard, "Select Multiple...", Color.parseColor("#0A84FF"), density, () -> {
            dialog.dismiss();
            toggleSelection(item.id);
        });

        addIosMenuRow(menuCard, "Delete Message", Color.parseColor("#FF453A"), density, () -> {
            dialog.dismiss();
            actionListener.onDeleteMessage(item, pos);
        });

        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                (int) (250 * density), LinearLayout.LayoutParams.WRAP_CONTENT);
        menuCard.setLayoutParams(menuLp);
        root.addView(menuCard);

        dialog.setContentView(root);
        dialog.show();
    }

    private void addIosMenuRow(LinearLayout parent, String label, int textColor, float density, Runnable onClick) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(15f);
        tv.setPadding((int) (16 * density), (int) (13 * density), (int) (16 * density), (int) (13 * density));
        tv.setOnClickListener(v -> onClick.run());
        parent.addView(tv);

        View divider = new View(context);
        divider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        divider.setBackgroundColor(Color.parseColor("#3A3A3C"));
        parent.addView(divider);
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        LinearLayout rowWrapper, container, bubbleBox;
        TextView tvDateHeader, tvBody, tvDeliveredStatus, tvTapbackBadge;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            rowWrapper = itemView.findViewById(R.id.layoutRowWrapper);
            container = itemView.findViewById(R.id.layoutBubbleContainer);
            bubbleBox = itemView.findViewById(R.id.bubbleBox);
            tvDateHeader = itemView.findViewById(R.id.tvDateHeader);
            tvBody = itemView.findViewById(R.id.tvMessageBody);
            tvDeliveredStatus = itemView.findViewById(R.id.tvDeliveredStatus);
            tvTapbackBadge = itemView.findViewById(R.id.tvTapbackBadge);
        }
    }
}
