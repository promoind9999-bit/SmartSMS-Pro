package com.smartsms.pro.ui;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.ConversationAdapter;
import com.smartsms.pro.model.Conversation;
import com.smartsms.pro.parser.SmartSmsEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private final List<Conversation> allConversations = new ArrayList<>();
    private final List<Conversation> filteredConversations = new ArrayList<>();
    private ConversationAdapter adapter;
    private SwipeRefreshLayout swipeRefresh;
    private MaterialButton btnSetDefault;
    private TextView tvTotalCredit, tvTotalDebit;
    private String selectedCategory = "All";
    private String searchQuery = "";

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> loadSmsThreads());

    private final ActivityResultLauncher<Intent> defaultRoleLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> checkDefaultSmsRole());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        swipeRefresh = findViewById(R.id.swipeRefresh);
        btnSetDefault = findViewById(R.id.btnSetDefault);
        tvTotalCredit = findViewById(R.id.tvTotalCredit);
        tvTotalDebit = findViewById(R.id.tvTotalDebit);
        EditText etSearch = findViewById(R.id.etSearch);
        TabLayout tabCategories = findViewById(R.id.tabCategories);
        RecyclerView rvConversations = findViewById(R.id.rvConversations);

        rvConversations.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ConversationAdapter(this, filteredConversations, conv -> {
            Intent intent = new Intent(this, ChatActivity.class);
            intent.putExtra("address", conv.address);
            intent.putExtra("name", conv.displayName);
            startActivity(intent);
        });
        rvConversations.setAdapter(adapter);

        findViewById(R.id.fabNewMessage).setOnClickListener(v -> {
            Intent intent = new Intent(this, ChatActivity.class);
            intent.putExtra("is_new", true);
            startActivity(intent);
        });

        btnSetDefault.setOnClickListener(v -> requestDefaultSmsRole());

        swipeRefresh.setOnRefreshListener(() -> {
            loadSmsThreads();
            swipeRefresh.setRefreshing(false);
        });

        tabCategories.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedCategory = tab.getText() != null ? tab.getText().toString() : "All";
                applyFilters();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString().trim().toLowerCase();
                applyFilters();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        checkPermissionsAndLoad();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkDefaultSmsRole();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
            loadSmsThreads();
        }
    }

    private void checkDefaultSmsRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                btnSetDefault.setVisibility(roleManager.isRoleHeld(RoleManager.ROLE_SMS) ? View.GONE : View.VISIBLE);
            }
        } else {
            String defaultPkg = Telephony.Sms.getDefaultSmsPackage(this);
            btnSetDefault.setVisibility(getPackageName().equals(defaultPkg) ? View.GONE : View.VISIBLE);
        }
    }

    private void requestDefaultSmsRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                defaultRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS));
            }
        } else {
            Intent intent = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
            intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
            startActivity(intent);
        }
    }

    private void checkPermissionsAndLoad() {
        List<String> needed = new ArrayList<>();
        String[] perms = {
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_STATE
        };
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        if (!needed.isEmpty()) {
            permissionLauncher.launch(needed.toArray(new String[0]));
        } else {
            loadSmsThreads();
        }
    }

    private void loadSmsThreads() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        Map<String, Conversation> map = new LinkedHashMap<>();
        double totalCredit = 0.0;
        double totalDebit = 0.0;

        Uri uri = Uri.parse("content://sms");
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{"_id", "thread_id", "address", "body", "date", "read"},
                null, null, "date DESC LIMIT 500")) {

            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String address = cursor.getString(2);
                    if (address == null || address.trim().isEmpty()) continue;

                    if (!map.containsKey(address)) {
                        Conversation c = new Conversation();
                        c.threadId = cursor.getLong(1);
                        c.address = address;
                        c.snippet = cursor.getString(3);
                        c.date = cursor.getLong(4);
                        c.isUnread = cursor.getInt(5) == 0;
                        c.displayName = resolveContactName(address);

                        SmartSmsEngine.analyzeConversation(c);
                        if ("BANKING".equals(c.category) && c.bankAmount > 0) {
                            if (c.isCredit) totalCredit += c.bankAmount;
                            else totalDebit += c.bankAmount;
                        }
                        map.put(address, c);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        tvTotalCredit.setText(String.format(Locale.US, "Rs. %,.2f", totalCredit));
        tvTotalDebit.setText(String.format(Locale.US, "Rs. %,.2f", totalDebit));

        allConversations.clear();
        allConversations.addAll(map.values());
        applyFilters();
    }

    private String resolveContactName(String phone) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return phone;
        }
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phone));
            try (Cursor c = getContentResolver().query(uri, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    return c.getString(0);
                }
            }
        } catch (Exception ignored) {}
        return phone;
    }

    private void applyFilters() {
        filteredConversations.clear();
        for (Conversation c : allConversations) {
            boolean matchesTab = "All".equalsIgnoreCase(selectedCategory) ||
                    selectedCategory.equalsIgnoreCase(c.category);

            boolean matchesQuery = searchQuery.isEmpty() ||
                    (c.address != null && c.address.toLowerCase().contains(searchQuery)) ||
                    (c.displayName != null && c.displayName.toLowerCase().contains(searchQuery)) ||
                    (c.snippet != null && c.snippet.toLowerCase().contains(searchQuery));

            if (matchesTab && matchesQuery) {
                filteredConversations.add(c);
            }
        }
        adapter.notifyDataSetChanged();
    }
}
