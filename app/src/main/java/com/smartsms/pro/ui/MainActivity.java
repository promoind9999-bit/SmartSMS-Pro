package com.smartsms.pro.ui;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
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
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.smartsms.pro.R;
import com.smartsms.pro.adapter.CallLogAdapter;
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
    private final List<CallLogAdapter.CallRecord> allCalls = new ArrayList<>();
    private final List<CallLogAdapter.CallRecord> filteredCalls = new ArrayList<>();

    private ConversationAdapter smsAdapter;
    private CallLogAdapter callAdapter;
    private RecyclerView rvMainList;
    private SwipeRefreshLayout swipeRefresh;
    private MaterialButton btnSetDefault;
    private MaterialCardView cardFinanceSummary;
    private View scrollFilterPills;
    private FloatingActionButton fabAction;
    private TextView tvTotalCredit, tvTotalDebit;

    private int currentTab = 0; // 0 = Chats, 1 = Calls, 2 = Banking
    private String selectedPill = "All";
    private String searchQuery = "";

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> refreshCurrentTab());

    private final ActivityResultLauncher<Intent> defaultRoleLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> checkDefaultSmsRole());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rvMainList = findViewById(R.id.rvMainList);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        btnSetDefault = findViewById(R.id.btnSetDefault);
        cardFinanceSummary = findViewById(R.id.cardFinanceSummary);
        scrollFilterPills = findViewById(R.id.scrollFilterPills);
        fabAction = findViewById(R.id.fabAction);
        tvTotalCredit = findViewById(R.id.tvTotalCredit);
        tvTotalDebit = findViewById(R.id.tvTotalDebit);
        EditText etSearch = findViewById(R.id.etSearch);
        ChipGroup chipGroupFilters = findViewById(R.id.chipGroupFilters);
        BottomNavigationView bottomNav = findViewById(R.id.bottomNav);

        // Setup Bottom Navigation Tabs
        bottomNav.getMenu().add(Menu.NONE, 0, 0, "Chats").setIcon(android.R.drawable.ic_dialog_email);
        bottomNav.getMenu().add(Menu.NONE, 1, 1, "Calls").setIcon(android.R.drawable.ic_menu_call);
        bottomNav.getMenu().add(Menu.NONE, 2, 2, "Banking").setIcon(android.R.drawable.ic_menu_agenda);

        rvMainList.setLayoutManager(new LinearLayoutManager(this));
        smsAdapter = new ConversationAdapter(this, filteredConversations, conv -> {
            Intent intent = new Intent(this, ChatActivity.class);
            intent.putExtra("address", conv.address);
            intent.putExtra("name", conv.displayName);
            startActivity(intent);
        });
        callAdapter = new CallLogAdapter(this, filteredCalls);
        rvMainList.setAdapter(smsAdapter);

        bottomNav.setOnItemSelectedListener(item -> {
            currentTab = item.getItemId();
            updateTabUI();
            return true;
        });

        fabAction.setOnClickListener(v -> {
            if (currentTab == 1) {
                startActivity(new Intent(Intent.ACTION_DIAL));
            } else {
                Intent intent = new Intent(this, ChatActivity.class);
                intent.putExtra("is_new", true);
                startActivity(intent);
            }
        });

        btnSetDefault.setOnClickListener(v -> requestDefaultSmsRole());

        swipeRefresh.setOnRefreshListener(() -> {
            refreshCurrentTab();
            swipeRefresh.setRefreshing(false);
        });

        chipGroupFilters.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.chipPersonal)) selectedPill = "PERSONAL";
            else if (checkedIds.contains(R.id.chipOtp)) selectedPill = "OTP";
            else if (checkedIds.contains(R.id.chipPromo)) selectedPill = "PROMO";
            else selectedPill = "All";
            applyFilters();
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

    private void updateTabUI() {
        if (currentTab == 0) {
            scrollFilterPills.setVisibility(View.VISIBLE);
            cardFinanceSummary.setVisibility(View.GONE);
            fabAction.setImageResource(android.R.drawable.ic_dialog_email);
            rvMainList.setAdapter(smsAdapter);
            applyFilters();
        } else if (currentTab == 1) {
            scrollFilterPills.setVisibility(View.GONE);
            cardFinanceSummary.setVisibility(View.GONE);
            fabAction.setImageResource(android.R.drawable.ic_menu_call);
            rvMainList.setAdapter(callAdapter);
            loadCallLogs();
        } else {
            scrollFilterPills.setVisibility(View.GONE);
            cardFinanceSummary.setVisibility(View.VISIBLE);
            fabAction.setImageResource(android.R.drawable.ic_dialog_email);
            rvMainList.setAdapter(smsAdapter);
            applyFilters();
        }
    }

    private void refreshCurrentTab() {
        loadSmsThreads();
        if (currentTab == 1) loadCallLogs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkDefaultSmsRole();
        refreshCurrentTab();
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
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.CALL_PHONE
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

    private void loadCallLogs() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        allCalls.clear();
        try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION},
                null, null, CallLog.Calls.DATE + " DESC LIMIT 150")) {
            if (c != null) {
                while (c.moveToNext()) {
                    CallLogAdapter.CallRecord r = new CallLogAdapter.CallRecord();
                    r.name = c.getString(0);
                    r.number = c.getString(1);
                    r.type = c.getInt(2);
                    r.date = c.getLong(3);
                    r.duration = c.getLong(4);
                    allCalls.add(r);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        applyFilters();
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
                    boolean unreadRow = cursor.getInt(5) == 0;

                    if (!map.containsKey(address)) {
                        Conversation c = new Conversation();
                        c.threadId = cursor.getLong(1);
                        c.address = address;
                        c.snippet = cursor.getString(3);
                        c.date = cursor.getLong(4);
                        c.isUnread = unreadRow;
                        c.unreadCount = unreadRow ? 1 : 0;
                        c.displayName = resolveContactName(address);

                        SmartSmsEngine.analyzeConversation(c);
                        if ("BANKING".equals(c.category) && c.bankAmount > 0) {
                            if (c.isCredit) totalCredit += c.bankAmount;
                            else totalDebit += c.bankAmount;
                        }
                        map.put(address, c);
                    } else if (unreadRow) {
                        map.get(address).unreadCount++;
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
        if (currentTab == 1) {
            filteredCalls.clear();
            for (CallLogAdapter.CallRecord r : allCalls) {
                boolean match = searchQuery.isEmpty()
                        || (r.name != null && r.name.toLowerCase().contains(searchQuery))
                        || (r.number != null && r.number.toLowerCase().contains(searchQuery));
                if (match) filteredCalls.add(r);
            }
            callAdapter.notifyDataSetChanged();
            return;
        }

        filteredConversations.clear();
        for (Conversation c : allConversations) {
            boolean matchesTab;
            if (currentTab == 2) {
                matchesTab = "BANKING".equalsIgnoreCase(c.category);
            } else {
                matchesTab = "All".equalsIgnoreCase(selectedPill) || selectedPill.equalsIgnoreCase(c.category);
            }

            boolean matchesQuery = searchQuery.isEmpty()
                    || (c.address != null && c.address.toLowerCase().contains(searchQuery))
                    || (c.displayName != null && c.displayName.toLowerCase().contains(searchQuery))
                    || (c.snippet != null && c.snippet.toLowerCase().contains(searchQuery));

            if (matchesTab && matchesQuery) {
                filteredConversations.add(c);
            }
        }
        smsAdapter.notifyDataSetChanged();
    }
}
