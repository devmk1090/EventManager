package com.devproject.eventmanager;

import android.annotation.SuppressLint;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 내역 추가·수정 화면. 추가할 때는 보냄/받음을 고르고, 수정할 때는 방향을 바꿀 수 없다(테이블이 다르므로).
 * 추가할 때 ‘저장하고 계속’을 누르면 방향·날짜·경조사·관계를 남기고 금액·이름·메모만 비워 다음 내역을 받는다.
 * 저장 형식은 예전과 같다: 경조사·관계는 앞뒤 공백 포함(" 결혼식 "), 날짜는 "yyyy/M/d/요일", 금액은 숫자 문자열.
 */
public class EntryFormActivity extends AppCompatActivity {

    private static final String EXTRA_EDIT = "edit";
    private static final String EXTRA_DIRECTION = "direction";
    private static final String EXTRA_ID = "id";
    private static final String EXTRA_NAME = "name";
    private static final String EXTRA_DATE = "date";
    private static final String EXTRA_CATEGORY = "category";
    private static final String EXTRA_RELATION = "relation";
    private static final String EXTRA_MONEY = "money";
    private static final String EXTRA_MEMO = "memo";

    // 화면을 돌리는 등으로 다시 만들어질 때 남길 값 (글자 칸과 보냄/받음은 뷰가 스스로 남긴다)
    private static final String STATE_DATE = "state_date";
    private static final String STATE_DATE_CHANGED = "state_date_changed";
    private static final String STATE_CATEGORY = "state_category";
    private static final String STATE_RELATION = "state_relation";
    private static final String STATE_SAVED_COUNT = "state_saved_count";

    private static final String[] CATEGORIES = {"결혼식", "돌잔치", "장례식", "환갑", "칠순", "생일",
            "출산", "입학·졸업", "개업", "집들이", "기타"};
    private static final String[] RELATIONS = {"친구", "친척", "회사", "대학교", "가족", "지인", "기타"};
    private static final int MAX_DIGITS = 12;
    private static final long MAX_AMOUNT = 999_999_999_999L;

    private InOutDatabase database;
    private boolean editMode;
    private Entry.Direction direction;
    private int entryId;
    private String originalName = "";
    private String originalDate = "";
    private String originalCategory = "";
    private String originalRelation = "";

    private EntryDate selectedDate; // null = 날짜 없음 (예전 버전에서 날짜 없이 저장한 내역)
    private boolean dateChanged;
    private int savedCount; // ‘저장하고 계속’으로 이번에 추가한 건수

    private EditText moneyInput;
    private TextView moneyKorean;
    private EditText nameInput;
    private EditText memoInput;
    private TextView dateText;
    private ChipGroup categoryGroup;
    private ChipGroup relationGroup;
    private View saveButton;

    // 이름이 같은 다른 내역 안내 (이 분과 주고받은 내역)
    private List<Entry> allEntries = new ArrayList<>();
    private View personHint;
    private TextView personHintTitle;
    private TextView personHintAmounts;
    private final Handler hintHandler = new Handler(Looper.getMainLooper());
    private final Runnable hintUpdater = this::updatePersonHint;

    public static Intent newEntryIntent(Context context, Entry.Direction direction) {
        return new Intent(context, EntryFormActivity.class)
                .putExtra(EXTRA_DIRECTION, direction.name());
    }

    /** 이름을 채운 새 내역 (사람별 화면의 추가 버튼) */
    public static Intent newEntryIntent(Context context, Entry.Direction direction, String name) {
        return newEntryIntent(context, direction).putExtra(EXTRA_NAME, name);
    }

    public static Intent editIntent(Context context, Entry entry) {
        return new Intent(context, EntryFormActivity.class)
                .putExtra(EXTRA_EDIT, true)
                .putExtra(EXTRA_DIRECTION, entry.direction.name())
                .putExtra(EXTRA_ID, entry.id)
                .putExtra(EXTRA_NAME, entry.name)
                .putExtra(EXTRA_DATE, entry.date)
                .putExtra(EXTRA_CATEGORY, entry.category)
                .putExtra(EXTRA_RELATION, entry.relation)
                .putExtra(EXTRA_MONEY, entry.money)
                .putExtra(EXTRA_MEMO, entry.memo);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_entry_form);
        new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(true);

        // 위는 상태 표시줄, 아래는 내비게이션 바와 키보드 중 큰 쪽만큼 띄워 저장 버튼이 가려지지 않게 한다
        View root = findViewById(R.id.form_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });

        database = InOutDatabase.getInstance(this);
        database.open();
        allEntries = database.selectAll();

        Intent intent = getIntent();
        editMode = intent.getBooleanExtra(EXTRA_EDIT, false);
        direction = directionOf(intent.getStringExtra(EXTRA_DIRECTION));
        if (editMode) {
            entryId = intent.getIntExtra(EXTRA_ID, -1);
            originalName = orEmpty(intent.getStringExtra(EXTRA_NAME));
            originalDate = orEmpty(intent.getStringExtra(EXTRA_DATE));
            originalCategory = orEmpty(intent.getStringExtra(EXTRA_CATEGORY));
            originalRelation = orEmpty(intent.getStringExtra(EXTRA_RELATION));
        }

        moneyInput = findViewById(R.id.money_input);
        moneyKorean = findViewById(R.id.money_korean);
        nameInput = findViewById(R.id.name_input);
        memoInput = findViewById(R.id.memo_input);
        dateText = findViewById(R.id.date_text);
        categoryGroup = findViewById(R.id.category_group);
        relationGroup = findViewById(R.id.relation_group);
        saveButton = findViewById(R.id.btn_save);

        findViewById(R.id.btn_close).setOnClickListener(v -> finish());
        setUpHeaderAndDirection();
        setUpMoney();
        setUpDate();

        String categoryLabel = originalCategory.trim();
        String relationLabel = originalRelation.trim();
        if (savedInstanceState != null) {
            selectedDate = EntryDate.parse(savedInstanceState.getString(STATE_DATE));
            dateChanged = savedInstanceState.getBoolean(STATE_DATE_CHANGED);
            showDate();
            categoryLabel = orEmpty(savedInstanceState.getString(STATE_CATEGORY));
            relationLabel = orEmpty(savedInstanceState.getString(STATE_RELATION));
            savedCount = savedInstanceState.getInt(STATE_SAVED_COUNT);
        }
        addChips(categoryGroup, categoryChoices(), categoryLabel);
        addChips(relationGroup, Arrays.asList(RELATIONS), relationLabel);
        findViewById(R.id.btn_category_custom).setOnClickListener(v -> askCustomCategory());
        scrollToChecked(findViewById(R.id.category_scroll), categoryGroup);
        scrollToChecked(findViewById(R.id.relation_scroll), relationGroup);

        if (editMode) {
            nameInput.setText(originalName);
            memoInput.setText(orEmpty(intent.getStringExtra(EXTRA_MEMO)));
            long amount = MoneyFormat.parse(intent.getStringExtra(EXTRA_MONEY));
            moneyInput.setText(amount > 0 ? MoneyFormat.digits(amount) : "");
        } else if (intent.hasExtra(EXTRA_NAME)) {
            nameInput.setText(orEmpty(intent.getStringExtra(EXTRA_NAME)));
        }
        setUpPersonHint();

        saveButton.setOnClickListener(v -> save(false));
        View continueButton = findViewById(R.id.btn_save_continue);
        continueButton.setVisibility(editMode ? View.GONE : View.VISIBLE);
        continueButton.setOnClickListener(v -> save(true));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_DATE, selectedDate == null ? "" : selectedDate.toStorage(Locale.ROOT));
        outState.putBoolean(STATE_DATE_CHANGED, dateChanged);
        outState.putString(STATE_CATEGORY, checkedLabel(categoryGroup));
        outState.putString(STATE_RELATION, checkedLabel(relationGroup));
        outState.putInt(STATE_SAVED_COUNT, savedCount);
    }

    // 사람별 화면에서 내역을 고치고 돌아올 수 있으니 다시 읽는다
    @Override
    protected void onResume() {
        super.onResume();
        allEntries = database.selectAll();
        updatePersonHint();
    }

    @Override
    protected void onDestroy() {
        hintHandler.removeCallbacks(hintUpdater);
        super.onDestroy();
    }

    /** 이름을 쓰면 잠시 뒤 같은 이름의 다른 내역을 찾아 안내한다 (얼마를 주고받았는지 보고 금액을 정하도록) */
    private void setUpPersonHint() {
        personHint = findViewById(R.id.person_hint);
        personHintTitle = findViewById(R.id.person_hint_title);
        personHintAmounts = findViewById(R.id.person_hint_amounts);
        personHint.setOnClickListener(v ->
                startActivity(PersonActivity.newIntent(this, nameInput.getText().toString())));
        nameInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                hintHandler.removeCallbacks(hintUpdater);
                hintHandler.postDelayed(hintUpdater, 250);
            }
        });
    }

    private void updatePersonHint() {
        if (personHint == null) {
            return;
        }
        List<Entry> others = new ArrayList<>();
        for (Entry entry : EntryStats.withName(allEntries, nameInput.getText().toString())) {
            if (editMode && entry.direction == direction && entry.id == entryId) {
                continue; // 지금 고치고 있는 내역은 빼고
            }
            others.add(entry);
        }
        if (others.isEmpty()) {
            personHint.setVisibility(View.GONE);
            return;
        }
        personHintTitle.setText(getString(R.string.person_hint_title, others.size()));
        personHintAmounts.setText(getString(R.string.person_hint_amounts,
                MoneyFormat.korean(EntryStats.sum(others, Entry.Direction.RECEIVED)),
                MoneyFormat.korean(EntryStats.sum(others, Entry.Direction.SENT))));
        personHint.setVisibility(View.VISIBLE);
    }

    private void setUpHeaderAndDirection() {
        TextView title = findViewById(R.id.form_title);
        RadioGroup directionGroup = findViewById(R.id.direction_group);
        View deleteButton = findViewById(R.id.btn_delete);
        if (editMode) {
            title.setText(direction == Entry.Direction.RECEIVED
                    ? R.string.form_title_edit_received : R.string.form_title_edit_sent);
            directionGroup.setVisibility(View.GONE);
            deleteButton.setVisibility(View.VISIBLE);
            deleteButton.setOnClickListener(v -> confirmDelete());
        } else {
            title.setText(R.string.form_title_new);
            directionGroup.check(direction == Entry.Direction.RECEIVED ? R.id.direction_received : R.id.direction_sent);
            directionGroup.setOnCheckedChangeListener((group, checkedId) ->
                    direction = checkedId == R.id.direction_received ? Entry.Direction.RECEIVED : Entry.Direction.SENT);
        }
    }

    private void setUpMoney() {
        moneyInput.addTextChangedListener(new TextWatcher() {
            private boolean formatting;

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                if (formatting) {
                    return;
                }
                formatting = true;
                String digits = s.toString().replaceAll("[^0-9]", "");
                if (digits.length() > MAX_DIGITS) {
                    digits = digits.substring(0, MAX_DIGITS);
                }
                long amount = MoneyFormat.parse(digits);
                String formatted = digits.isEmpty() ? "" : MoneyFormat.digits(amount);
                if (!formatted.equals(s.toString())) {
                    s.replace(0, s.length(), formatted);
                    moneyInput.setSelection(s.length()); // 입력 필터가 글자를 덜어낼 수 있으니 실제 길이로
                }
                showKoreanAmount(amount);
                formatting = false;
            }
        });
        findViewById(R.id.quick_10k).setOnClickListener(v -> addAmount(10_000));
        findViewById(R.id.quick_50k).setOnClickListener(v -> addAmount(50_000));
        findViewById(R.id.quick_100k).setOnClickListener(v -> addAmount(100_000));
        findViewById(R.id.quick_clear).setOnClickListener(v -> moneyInput.setText(""));
    }

    private void addAmount(long add) {
        long amount = Math.min(MAX_AMOUNT, MoneyFormat.parse(moneyInput.getText().toString()) + add);
        moneyInput.setText(MoneyFormat.digits(amount));
        moneyInput.setSelection(moneyInput.getText().length());
    }

    private void showKoreanAmount(long amount) {
        if (amount > 0) {
            moneyKorean.setText(MoneyFormat.korean(amount));
            moneyKorean.setVisibility(View.VISIBLE);
        } else {
            moneyKorean.setVisibility(View.INVISIBLE);
        }
    }

    private void setUpDate() {
        if (editMode) {
            selectedDate = EntryDate.parse(originalDate);
        } else {
            Calendar today = Calendar.getInstance();
            selectedDate = EntryDate.of(today.get(Calendar.YEAR), today.get(Calendar.MONTH) + 1,
                    today.get(Calendar.DAY_OF_MONTH));
        }
        showDate();
        findViewById(R.id.date_row).setOnClickListener(v -> pickDate());
    }

    private void pickDate() {
        Calendar today = Calendar.getInstance();
        int year = selectedDate != null ? selectedDate.year : today.get(Calendar.YEAR);
        int month = selectedDate != null ? selectedDate.month - 1 : today.get(Calendar.MONTH);
        int day = selectedDate != null ? selectedDate.day : today.get(Calendar.DAY_OF_MONTH);
        new DatePickerDialog(this, (view, pickedYear, pickedMonth, pickedDay) -> {
            selectedDate = EntryDate.of(pickedYear, pickedMonth + 1, pickedDay);
            dateChanged = true;
            showDate();
        }, year, month, day).show();
    }

    private void showDate() {
        dateText.setText(selectedDate == null ? getString(R.string.no_date) : selectedDate.longText());
    }

    /** 경조사 선택지: 기본 항목 다음에, 직접 입력해 쓴 적이 있는 이름 */
    private List<String> categoryChoices() {
        List<String> labels = new ArrayList<>(Arrays.asList(CATEGORIES));
        for (String used : EntryStats.categoryLabels(allEntries)) {
            if (!labels.contains(used)) {
                labels.add(used);
            }
        }
        return labels;
    }

    /** 선택지로 칩을 만든다. 고를 값이 선택지에 없으면(예전 버전에서 저장한 값 등) 그 값도 칩으로 넣어 그대로 둘 수 있게 한다. */
    private void addChips(ChipGroup group, List<String> choices, String selectedLabel) {
        for (String label : choices) {
            addChip(group, label);
        }
        if (!selectedLabel.isEmpty()) {
            checkLabel(group, selectedLabel);
        }
    }

    private Chip addChip(ChipGroup group, String label) {
        Chip chip = (Chip) getLayoutInflater().inflate(R.layout.item_choice_chip, group, false);
        chip.setId(View.generateViewId());
        chip.setSaveEnabled(false); // id가 매번 달라지므로 고른 값은 onSaveInstanceState에서 이름으로 남긴다
        chip.setText(label);
        chip.setTag(label);
        group.addView(chip);
        return chip;
    }

    /** 이름이 같은 칩을 고른다. 없으면 만들어서 고른다. */
    private void checkLabel(ChipGroup group, String label) {
        View chip = group.findViewWithTag(label);
        group.check(chip != null ? chip.getId() : addChip(group, label).getId());
    }

    /** 목록에 없는 경조사 이름을 직접 쓴다. 저장하면 다음부터 선택지에 나온다. */
    @SuppressLint("InflateParams") // 대화상자 내용에는 부모 뷰가 없다
    private void askCustomCategory() {
        View view = getLayoutInflater().inflate(R.layout.dialog_custom_category, null);
        EditText input = view.findViewById(R.id.custom_category_input);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.custom_category_title)
                .setView(view)
                .setPositiveButton(R.string.action_ok, (d, which) -> useCustomCategory(input))
                .setNegativeButton(R.string.action_cancel, null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            useCustomCategory(input);
            dialog.dismiss();
            return true;
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.show();
        input.requestFocus();
    }

    private void useCustomCategory(EditText input) {
        String label = input.getText().toString().trim();
        if (label.isEmpty()) {
            return; // 고르던 값을 그대로 둔다
        }
        checkLabel(categoryGroup, label);
        scrollToChecked(findViewById(R.id.category_scroll), categoryGroup);
    }

    /** 고른 칩이 가로 목록 밖에 있으면 보이도록 스크롤한다 */
    private static void scrollToChecked(HorizontalScrollView scroll, ChipGroup group) {
        int id = group.getCheckedChipId();
        if (id == View.NO_ID) {
            return;
        }
        View chip = group.findViewById(id);
        scroll.post(() -> {
            int overflow = chip.getRight() + scroll.getPaddingLeft() + scroll.getPaddingRight() - scroll.getWidth();
            if (overflow > scroll.getScrollX() || chip.getLeft() < scroll.getScrollX()) {
                scroll.scrollTo(Math.max(0, overflow), 0);
            }
        });
    }

    private static String checkedLabel(ChipGroup group) {
        int id = group.getCheckedChipId();
        if (id == View.NO_ID) {
            return "";
        }
        View chip = group.findViewById(id);
        return chip == null ? "" : (String) chip.getTag();
    }

    /** keepGoing이면 저장한 뒤 화면을 닫지 않고 다음 내역을 받는다 */
    private void save(boolean keepGoing) {
        if (isFinishing()) {
            return; // 저장하고 닫히는 중에 한 번 더 누른 것
        }
        String name = nameInput.getText().toString().trim();
        long amount = MoneyFormat.parse(moneyInput.getText().toString());
        String categoryLabel = checkedLabel(categoryGroup);
        String relationLabel = checkedLabel(relationGroup);
        String memo = memoInput.getText().toString().trim();

        if (name.isEmpty()) {
            showError(R.string.error_name);
            nameInput.requestFocus();
            return;
        }
        if (amount <= 0) {
            showError(R.string.error_amount);
            return;
        }
        if (categoryLabel.isEmpty()) {
            showError(R.string.error_category);
            return;
        }
        if (relationLabel.isEmpty()) {
            showError(R.string.error_relation);
            return;
        }

        // 바꾸지 않은 값은 저장된 원문을 그대로 쓴다(공백·요일 언어까지 유지)
        String category = editMode && categoryLabel.equals(originalCategory.trim()) ? originalCategory : " " + categoryLabel + " ";
        String relation = editMode && relationLabel.equals(originalRelation.trim()) ? originalRelation : " " + relationLabel + " ";
        String date;
        if (editMode && !dateChanged) {
            date = originalDate;
        } else {
            date = selectedDate == null ? "" : selectedDate.toStorage(Locale.getDefault());
        }
        String money = String.valueOf(amount);

        boolean duplicate;
        if (editMode) {
            // (이름, 날짜, 경조사, 관계)를 바꿀 때만 검사해서, 예전 버전에서 생긴 중복 항목도 금액·메모는 고칠 수 있게 한다
            boolean keyChanged = !name.equals(originalName) || !date.equals(originalDate)
                    || !category.equals(originalCategory) || !relation.equals(originalRelation);
            duplicate = keyChanged && database.hasOtherItem(direction, entryId, name, date, category, relation);
        } else {
            duplicate = database.exists(direction, name, date, category, relation);
        }
        if (duplicate) {
            // 같은 행사에 이름이 같은 다른 분이 올 수 있으므로 막지 않고 물어본다
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.duplicate_title)
                    .setMessage(R.string.duplicate_message)
                    .setPositiveButton(R.string.action_save_anyway, (dialog, which) ->
                            store(name, date, category, relation, money, memo, keepGoing))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
            return;
        }
        store(name, date, category, relation, money, memo, keepGoing);
    }

    private void store(String name, String date, String category, String relation, String money, String memo,
                       boolean keepGoing) {
        boolean saved = editMode
                ? database.update(direction, entryId, name, date, category, relation, money, memo)
                : database.insert(direction, name, date, category, relation, money, memo);
        if (!saved) {
            showError(R.string.error_save);
            return;
        }
        if (keepGoing) {
            startNext(name, MoneyFormat.parse(money));
            return;
        }
        Toast.makeText(this, editMode ? R.string.saved_edit : R.string.saved_new, Toast.LENGTH_SHORT).show();
        finish();
    }

    /** 방금 저장한 방향·날짜·경조사·관계는 그대로 두고 금액·이름·메모만 비운다 */
    private void startNext(String savedName, long savedAmount) {
        savedCount++;
        allEntries = database.selectAll();
        moneyInput.setText("");
        nameInput.setText("");
        memoInput.setText("");
        ((NestedScrollView) findViewById(R.id.form_scroll)).smoothScrollTo(0, 0);
        moneyInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(moneyInput, InputMethodManager.SHOW_IMPLICIT);
        }
        String message = getString(R.string.saved_continue, savedName, MoneyFormat.korean(savedAmount), savedCount);
        Snackbar.make(saveButton, message, Snackbar.LENGTH_SHORT).setAnchorView(saveButton).show();
    }

    private void confirmDelete() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(R.string.delete_confirm_message)
                .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                    if (database.delete(direction, entryId)) {
                        Toast.makeText(this, R.string.deleted, Toast.LENGTH_SHORT).show();
                        finish();
                    } else {
                        showError(R.string.error_delete);
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showError(@StringRes int message) {
        Snackbar.make(saveButton, message, Snackbar.LENGTH_SHORT).setAnchorView(saveButton).show();
    }

    private static Entry.Direction directionOf(String name) {
        return Entry.Direction.RECEIVED.name().equals(name) ? Entry.Direction.RECEIVED : Entry.Direction.SENT;
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
