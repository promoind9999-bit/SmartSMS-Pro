package com.smartsms.pro.adapter;

import android.content.Context;
import android.content.res.Configuration;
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
import com.smartsms.pro.ui.IosBubbleDrawable;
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
        float density = context.getResources().getDisplayMetrics().density;

        h.rowWrapper.setBackgroundColor(isSelected ? Color.parseColor("#26007AFF") : Color.TRANSPARENT);

        // iOS Centered Timestamp Header
        if (position == 0 || (item.date - messages.get(position - 1).date) > 3600000L) {
            h.tvDateHeader.setVisibility(View.VISIBLE);
            h.tvDateHeader.setText(DateFormat.format("EEE, d MMM  h:mm a", item.date));
        } else {
            h.tvDateHeader.setVisibility(View.GONE);
        }

        // Show tail only on the last bubble of a consecutive group (iOS behavior)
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
            // iOS Signature SMS Green (#34C759)
            int bubbleColor = Color.parseColor("#34C759");
            h.bubbleBox.setBackground(new IosBubbleDrawable(bubbleColor, true, isLastInGroup, density));
            h.bubbleBox.setPadding(padSide, padVert, padTailSide, padVert);
            h.tvBody.setTextColor(Color.WHITE);
            h.tvBody.setLinkTextColor(Color.WHITE);
        } else {
            // iOS Incoming Gray (#E9E9EB Light / #262629 Dark)
            int bubbleColor = isDark ? Color.parseColor("#262629") : Color.parseColor("#E9E9EB");
            h.bubbleBox.setBackground(new IosBubbleDrawable(bubbleColor, false, isLastInGroup, density));
            h.bubbleBox.setPadding(padTailSide, padVert, padSide, padVert);
            h.tvBody.setTextColor(isDark ? Color.WHITE : Color.BLACK);
            h.tvBody.setLinkTextColor(Color.parseColor("#007AFF"));
        }

        // "Delivered" label below the very last outgoing message
        if (isSent && position == messages.size() - 1) {
            h.tvDeliveredStatus.setVisibility(View.VISIBLE);
        } else {
            h.tvDeliveredStatus.setVisibility(View.GONE);
        }

        h.tvBody.setText(item.body);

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
        h.bubbleBox.setOnLongClickListener(longClick);
        h.rowWrapper.setOnClickListener(click);
        h.bubbleBox.setOnClickListener(click);
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        LinearLayout rowWrapper, container, bubbleBox;
        TextView tvDateHeader, tvBody, tvDeliveredStatus;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            rowWrapper = itemView.findViewById(R.id.layoutRowWrapper);
            container = itemView.findViewById(R.id.layoutBubbleContainer);
            bubbleBox = itemView.findViewById(R.id.bubbleBox);
            tvDateHeader = itemView.findViewById(R.id.tvDateHeader);
            tvBody = itemView.findViewById(R.id.tvMessageBody);
            tvDeliveredStatus = itemView.findViewById(R.id.tvDeliveredStatus);
        }
    }
}
