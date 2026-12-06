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
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.smartsms.pro.R;
import com.smartsms.pro.model.SmsItem;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    public interface OnSelectionChanged {
        void onSelectionChanged(int count);
    }

    private final Context context;
    private final List<SmsItem> messages;
    private final Set<Long> selectedIds = new HashSet<>();
    private final OnSelectionChanged selectionListener;

    public ChatAdapter(Context context, List<SmsItem> messages, OnSelectionChanged selectionListener) {
        this.context = context;
        this.messages = messages;
        this.selectionListener = selectionListener;
    }

    public Set<Long> getSelectedIds() {
        return selectedIds;
    }

    public void clearSelection() {
        selectedIds.clear();
        notifyDataSetChanged();
        selectionListener.onSelectionChanged(0);
    }

    private void toggleSelection(long id) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
        } else {
            selectedIds.add(id);
        }
        notifyDataSetChanged();
        selectionListener.onSelectionChanged(selectedIds.size());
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

        h.rowWrapper.setBackgroundColor(isSelected ? Color.parseColor("#3300A884") : Color.TRANSPARENT);

        if (position == 0 || (item.date - messages.get(position - 1).date) > 7200000L) {
            h.tvDateHeader.setVisibility(View.VISIBLE);
            h.tvDateHeader.setText(DateFormat.format("EEEE d MMM • h:mm a", item.date));
        } else {
            h.tvDateHeader.setVisibility(View.GONE);
        }

        boolean sameAsPrev = position > 0 && messages.get(position - 1).type == item.type
                && (item.date - messages.get(position - 1).date) < 300000L;
        boolean sameAsNext = position < messages.size() - 1 && messages.get(position + 1).type == item.type
                && (messages.get(position + 1).date - item.date) < 300000L;

        float big = 48f;
        float small = 10f;
        ShapeAppearanceModel.Builder shape = new ShapeAppearanceModel.Builder();

        if (isSent) {
            shape.setTopLeftCornerSize(big).setBottomLeftCornerSize(big)
                 .setTopRightCornerSize(sameAsPrev ? small : big)
                 .setBottomRightCornerSize(sameAsNext ? small : big);
        } else {
            shape.setTopRightCornerSize(big).setBottomRightCornerSize(big)
                 .setTopLeftCornerSize(sameAsPrev ? small : big)
                 .setBottomLeftCornerSize(sameAsNext ? small : big);
        }
        h.cardBubble.setShapeAppearanceModel(shape.build());
        h.container.setGravity(isSent ? Gravity.END : Gravity.START);

        if (isSent) {
            // WhatsApp Signature Teal/Green Outgoing Bubble
            h.cardBubble.setCardBackgroundColor(Color.parseColor("#005C4B"));
            h.tvBody.setTextColor(Color.WHITE);
            h.tvBody.setLinkTextColor(Color.parseColor("#A7F3D0"));
            h.tvMeta.setTextColor(Color.parseColor("#A7F3D0"));
            h.tvMeta.setText(DateFormat.format("h:mm a", item.date) + " ✓✓");
        } else {
            int surfaceHigh = resolveThemeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh);
            int onSurface = resolveThemeColor(com.google.android.material.R.attr.colorOnSurface);
            int onSurfaceVariant = resolveThemeColor(com.google.android.material.R.attr.colorOnSurfaceVariant);
            h.cardBubble.setCardBackgroundColor(surfaceHigh);
            h.tvBody.setTextColor(onSurface);
            h.tvBody.setLinkTextColor(Color.parseColor("#34B7F1"));
            h.tvMeta.setTextColor(onSurfaceVariant);
            h.tvMeta.setText(DateFormat.format("h:mm a", item.date));
        }

        h.tvBody.setText(item.body);

        // Long-press to start selection; tap to toggle when selection is active
        View.OnLongClickListener longClick = v -> {
            toggleSelection(item.id);
            return true;
        };
        View.OnClickListener click = v -> {
            if (!selectedIds.isEmpty()) {
                toggleSelection(item.id);
            }
        };

        h.rowWrapper.setOnLongClickListener(longClick);
        h.cardBubble.setOnLongClickListener(longClick);
        h.rowWrapper.setOnClickListener(click);
        h.cardBubble.setOnClickListener(click);
    }

    private int resolveThemeColor(int attr) {
        TypedArray a = context.obtainStyledAttributes(new int[]{attr});
        int color = a.getColor(0, Color.DKGRAY);
        a.recycle();
        return color;
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        LinearLayout rowWrapper, container;
        MaterialCardView cardBubble;
        TextView tvDateHeader, tvBody, tvMeta;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            rowWrapper = itemView.findViewById(R.id.layoutRowWrapper);
            container = itemView.findViewById(R.id.layoutBubbleContainer);
            cardBubble = itemView.findViewById(R.id.cardBubble);
            tvDateHeader = itemView.findViewById(R.id.tvDateHeader);
            tvBody = itemView.findViewById(R.id.tvMessageBody);
            tvMeta = itemView.findViewById(R.id.tvMessageMeta);
        }
    }
}
