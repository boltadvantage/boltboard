/*
 * Copyright (C) 2013 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.keyboard.emoji;

import java.util.HashMap;
import java.util.Map;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import helium314.keyboard.event.HapticEvent;
import helium314.keyboard.keyboard.Key;
import helium314.keyboard.keyboard.Keyboard;
import helium314.keyboard.keyboard.KeyboardActionListener;
import helium314.keyboard.keyboard.KeyboardElement;
import helium314.keyboard.keyboard.KeyboardLayoutSet;
import helium314.keyboard.keyboard.KeyboardSwitcher;
import helium314.keyboard.keyboard.KeyboardView;
import helium314.keyboard.keyboard.MainKeyboardView;
import helium314.keyboard.keyboard.PointerTracker;
import helium314.keyboard.keyboard.internal.KeyDrawParams;
import helium314.keyboard.keyboard.internal.KeyVisualAttributes;
import helium314.keyboard.keyboard.internal.keyboard_parser.EmojiParserKt;
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode;
import helium314.keyboard.latin.AudioAndHapticFeedbackManager;
import helium314.keyboard.latin.R;
import helium314.keyboard.latin.RichInputMethodManager;
import helium314.keyboard.latin.RichInputMethodSubtype;
import helium314.keyboard.latin.SingleDictionaryFacilitator;
import helium314.keyboard.latin.common.ColorType;
import helium314.keyboard.latin.common.Colors;
import helium314.keyboard.latin.settings.Settings;
import helium314.keyboard.latin.settings.SettingsValues;
import helium314.keyboard.latin.utils.ResourceUtils;
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils;

import static helium314.keyboard.latin.common.Constants.NOT_A_COORDINATE;

/**
 * View class to implement Emoji palettes.
 * The Emoji keyboard consists of group of views layout/emoji_palettes_view.
 * <ol>
 * <li> Emoji category tabs.
 * <li> Delete button.
 * <li> Emoji keyboard pages that can be scrolled by swiping horizontally or by selecting a tab.
 * <li> Back to main keyboard button and enter button.
 * </ol>
 * Because of the above reasons, this class doesn't extend {@link KeyboardView}.
 */
public final class EmojiPalettesView extends LinearLayout
        implements View.OnClickListener, EmojiViewCallback {
    // BoltBoard: Gboard-style emoji list. Instead of one horizontally swiped page per category,
    // all categories are in a single vertical list: [header, page, page, ..., header, page, ...].
    // "Pages" are the existing chunks of a few emoji rows (DynamicGridKeyboard).
    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_PAGE = 1;

    private static final class EmojiPageHolder extends RecyclerView.ViewHolder {
        private EmojiPageHolder(View itemView) { super(itemView); }
    }

    private final class ContinuousEmojiAdapter extends RecyclerView.Adapter<EmojiPageHolder> {
        /** items: {viewType, category ordinal, page id} */
        private final java.util.ArrayList<int[]> mItems = new java.util.ArrayList<>();
        private final Map<Integer, Integer> mHeaderPositions = new HashMap<>();

        void rebuild() {
            mItems.clear();
            mHeaderPositions.clear();
            for (EmojiCategory.CategoryProperties props : mEmojiCategory.getShownCategories()) {
                final EmojiCategory.Category category = props.getCategory();
                mHeaderPositions.put(category.ordinal(), mItems.size());
                mItems.add(new int[] { VIEW_TYPE_HEADER, category.ordinal(), 0 });
                final int pages = mEmojiCategory.getCategoryPageCount(category);
                for (int i = 0; i < pages; i++)
                    mItems.add(new int[] { VIEW_TYPE_PAGE, category.ordinal(), i });
            }
            notifyDataSetChanged();
        }

        int getHeaderPosition(EmojiCategory.Category category) {
            final Integer pos = mHeaderPositions.get(category.ordinal());
            return pos == null ? 0 : pos;
        }

        EmojiCategory.Category getCategoryAt(int position) {
            if (position < 0 || position >= mItems.size()) return null;
            return EmojiCategory.Category.getEntries().get(mItems.get(position)[1]);
        }

        void notifyRecentsChanged() {
            final int header = getHeaderPosition(EmojiCategory.Category.RECENTS);
            notifyItemRangeChanged(header, 2); // header (may need to be shown/hidden) and the single recents page
        }

        @Override
        public int getItemViewType(int position) {
            return mItems.get(position)[0];
        }

        @NonNull
        @Override
        public EmojiPageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == VIEW_TYPE_HEADER) {
                final float density = getResources().getDisplayMetrics().density;
                final TextView header = new TextView(parent.getContext());
                header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                header.setTextColor(mColors.get(ColorType.EMOJI_CATEGORY));
                header.setPadding((int) (12 * density), (int) (10 * density), (int) (12 * density), (int) (4 * density));
                header.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new EmojiPageHolder(header);
            }
            final EmojiPageKeyboardView keyboardView = (EmojiPageKeyboardView) LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.emoji_keyboard_page, parent, false);
            keyboardView.setEmojiViewCallback(EmojiPalettesView.this);
            return new EmojiPageHolder(keyboardView);
        }

        @Override
        public void onBindViewHolder(@NonNull EmojiPageHolder holder, int position) {
            final int[] item = mItems.get(position);
            final EmojiCategory.Category category = EmojiCategory.Category.getEntries().get(item[1]);
            if (item[0] == VIEW_TYPE_HEADER) {
                final TextView header = (TextView) holder.itemView;
                header.setText(sectionTitle(category));
                // like Gboard: no "recent" section at all while there are no recent emojis
                final boolean hide = category == EmojiCategory.Category.RECENTS && getRecentsKeyboard().getSortedKeys().isEmpty();
                header.setVisibility(hide ? View.GONE : View.VISIBLE);
                final ViewGroup.LayoutParams lp = header.getLayoutParams();
                lp.height = hide ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
                header.setLayoutParams(lp);
                return;
            }
            final EmojiPageKeyboardView keyboardView = (EmojiPageKeyboardView) holder.itemView;
            keyboardView.setKeyboard(mEmojiCategory.getKeyboardFromAdapterPosition(category, item[2]));
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull EmojiPageHolder holder) {
            if (!(holder.itemView instanceof EmojiPageKeyboardView keyboardView)) return;
            keyboardView.releaseCurrentKey(false);
            keyboardView.deallocateMemory();
            final int pos = holder.getBindingAdapterPosition();
            if (getCategoryAt(pos) == EmojiCategory.Category.RECENTS) {
                // recents scrolled out of view: now it's fine to move recent emojis around
                getRecentsKeyboard().flushPendingRecentKeys();
                mPager.post(this::notifyRecentsChanged);
            }
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }
    }

    private String sectionTitle(EmojiCategory.Category category) {
        final int res = switch (category) {
            case RECENTS -> R.string.boltboard_emoji_section_recents;
            case SMILEYS -> R.string.boltboard_emoji_section_smileys;
            case PEOPLE -> R.string.boltboard_emoji_section_people;
            case NATURE -> R.string.boltboard_emoji_section_nature;
            case FOOD -> R.string.boltboard_emoji_section_food;
            case TRAVEL_PLACES -> R.string.boltboard_emoji_section_travel_places;
            case ACTIVITIES -> R.string.boltboard_emoji_section_activities;
            case OBJECTS -> R.string.boltboard_emoji_section_objects;
            case SYMBOLS -> R.string.boltboard_emoji_section_symbols;
            case FLAGS -> R.string.boltboard_emoji_section_flags;
            case EMOTICONS -> R.string.boltboard_emoji_section_emoticons;
        };
        return getContext().getString(res);
    }

    private ContinuousEmojiAdapter mAdapter;
    private LinearLayoutManager mLayoutManager;

    /** highlight the tab of the category currently at the top of the list, without scrolling */
    private void onListScrolled() {
        final int first = mLayoutManager.findFirstVisibleItemPosition();
        if (first == RecyclerView.NO_POSITION) return;
        // prefer the first item that is mostly visible, so a nearly scrolled-out header doesn't win
        final View firstView = mLayoutManager.findViewByPosition(first);
        int pos = first;
        if (firstView != null && firstView.getBottom() < firstView.getHeight() / 2)
            pos = first + 1;
        final EmojiCategory.Category category = mAdapter.getCategoryAt(pos);
        if (category != null && category != mEmojiCategory.getCurrentCategory())
            highlightCategory(category);
    }

    private static SingleDictionaryFacilitator sDictionaryFacilitator;

    private boolean initialized = false;
    private final Colors mColors;
    private final EmojiLayoutParams mEmojiLayoutParams;
    private LinearLayout mTabStrip;
    private EmojiCategoryPageIndicatorView mEmojiCategoryPageIndicatorView;
    private KeyboardActionListener mKeyboardActionListener = KeyboardActionListener.EMPTY_LISTENER;
    private final EmojiCategory mEmojiCategory;
    private RecyclerView mPager; // BoltBoard: single vertical list of all emoji categories

    public EmojiPalettesView(final Context context, final AttributeSet attrs) {
        this(context, attrs, R.attr.emojiPalettesViewStyle);
    }

    public EmojiPalettesView(final Context context, final AttributeSet attrs, final int defStyle) {
        super(context, attrs, defStyle);
        mColors = Settings.getValues().mColors;
        final KeyboardLayoutSet.Builder builder = new KeyboardLayoutSet.Builder(context, null, null);
        final Resources res = context.getResources();
        mEmojiLayoutParams = new EmojiLayoutParams(res);
        builder.setSubtype(RichInputMethodSubtype.Companion.getEmojiSubtype());
        builder.setKeyboardGeometry(ResourceUtils.getKeyboardWidth(context, Settings.getValues()),
                mEmojiLayoutParams.getEmojiKeyboardHeight());
        final KeyboardLayoutSet layoutSet = builder.build();
        final TypedArray emojiPalettesViewAttr = context.obtainStyledAttributes(attrs,
                R.styleable.EmojiPalettesView, defStyle, R.style.EmojiPalettesView);
        mEmojiCategory = new EmojiCategory(context, layoutSet, emojiPalettesViewAttr);
        emojiPalettesViewAttr.recycle();
        setFitsSystemWindows(true);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        final Resources res = getContext().getResources();
        // The main keyboard expands to the entire this {@link KeyboardView}.
        final int width = ResourceUtils.getKeyboardWidth(getContext(), Settings.getValues())
                + getPaddingLeft() + getPaddingRight();
        final int height = ResourceUtils.getSecondaryKeyboardHeight(res, Settings.getValues())
                + EmojiLayoutParams.extraPanelHeight(res) // BoltBoard: taller panel
                + getPaddingTop() + getPaddingBottom();
        mEmojiCategoryPageIndicatorView.mWidth = width;
        setMeasuredDimension(width, height);
    }

    private void addTab(LinearLayout host, EmojiCategory.Category category) {
        final ImageView iconView = new ImageView(getContext());
        mColors.setBackground(iconView, ColorType.STRIP_BACKGROUND);
        mColors.setColor(iconView, ColorType.EMOJI_CATEGORY);
        iconView.setScaleType(ImageView.ScaleType.CENTER);
        iconView.setImageResource(mEmojiCategory.getCategoryTabIcon(category));
        iconView.setContentDescription(mEmojiCategory.getAccessibilityDescription(category));
        iconView.setTag(category);
        host.addView(iconView);
        iconView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        iconView.setOnClickListener(this);
        if (category == EmojiCategory.Category.RECENTS) {
            iconView.setOnLongClickListener(v -> {
                AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_LONG_PRESS);
                clearRecentKeys();

                return true;
            });
        }
    }

    // BoltBoard: Gboard-style "Search" pill at the start of the emoji category strip
    private TextView mSearchPill;

    private void addSearchPill(LinearLayout host) {
        final Context context = getContext();
        final float density = getResources().getDisplayMetrics().density;
        final int textColor = mColors.get(ColorType.EMOJI_SEARCH_TEXT);
        final TextView pill = new TextView(context);
        pill.setText(R.string.boltboard_search_emoji_short);
        pill.setTextColor(textColor);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setSingleLine(true);
        final Drawable icon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.sym_keyboard_search_rounded);
        if (icon != null) {
            icon.mutate().setTint(textColor);
            final int iconSize = (int) (18 * density);
            icon.setBounds(0, 0, iconSize, iconSize);
            pill.setCompoundDrawables(icon, null, null, null);
            pill.setCompoundDrawablePadding((int) (6 * density));
        }
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(100 * density);
        bg.setColor(mColors.get(ColorType.EMOJI_SEARCH_BACKGROUND));
        pill.setBackground(bg);
        pill.setPadding((int) (12 * density), 0, (int) (18 * density), 0);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        final int margin = (int) (6 * density);
        lp.setMargins(margin, margin, margin, margin);
        pill.setLayoutParams(lp);
        pill.setContentDescription(context.getString(R.string.boltboard_search_emoji));
        pill.setOnClickListener(v -> {
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS);
            mKeyboardActionListener.onCodeInput(KeyCode.EMOJI_SEARCH, NOT_A_COORDINATE, NOT_A_COORDINATE, false);
        });
        host.addView(pill);
        mSearchPill = pill;
    }

    private void addGifPill(LinearLayout host) {
        final float density = getResources().getDisplayMetrics().density;
        final TextView pill = new TextView(getContext());
        pill.setText(R.string.gif);
        pill.setTextColor(mColors.get(ColorType.EMOJI_SEARCH_TEXT));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        pill.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pill.setGravity(Gravity.CENTER);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(100 * density);
        bg.setColor(mColors.get(ColorType.EMOJI_SEARCH_BACKGROUND));
        pill.setBackground(bg);
        pill.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        final int margin = (int) (6 * density);
        lp.setMargins(0, margin, margin, margin);
        pill.setLayoutParams(lp);
        pill.setOnClickListener(v -> {
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS);
            mKeyboardActionListener.onCodeInput(KeyCode.GIF_SEARCH, NOT_A_COORDINATE, NOT_A_COORDINATE, false);
        });
        host.addView(pill);
    }

    /** search only works if an emoji dictionary is available for one of the enabled languages */
    private void updateSearchPillVisibility() {
        if (mSearchPill == null) return;
        final SettingsValues sv = Settings.getValues();
        final java.util.List<java.util.Locale> dictLocales = DictionaryInfoUtils.INSTANCE.getLocalesWithEmojiDicts(getContext());
        boolean available = dictLocales.contains(sv.mLocale);
        for (java.util.Locale l : sv.mSecondaryLocales) available |= dictLocales.contains(l);
        mSearchPill.setVisibility(available ? View.VISIBLE : View.GONE);
    }

    @SuppressLint("ClickableViewAccessibility")
    public void initialize() { // needs to be delayed for access to EmojiTabStrip, which is not a child of this view
        if (initialized) return;
        mEmojiCategory.initialize();
        mTabStrip = (LinearLayout) KeyboardSwitcher.getInstance().getEmojiTabStrip();
        if (Settings.getValues().isSecondaryStripVisible()) {
            addSearchPill(mTabStrip);
            addGifPill(mTabStrip);
            for (EmojiCategory.CategoryProperties properties : mEmojiCategory.getShownCategories()) {
                addTab(mTabStrip, properties.getCategory());
            }
        }

        mPager = findViewById(R.id.emoji_pager);
        mLayoutManager = new LinearLayoutManager(getContext(), RecyclerView.VERTICAL, false);
        mPager.setLayoutManager(mLayoutManager);
        mAdapter = new ContinuousEmojiAdapter();
        mPager.setAdapter(mAdapter);
        mPager.setItemAnimator(null); // avoid flicker when recents are updated
        mPager.setPersistentDrawingCache(PERSISTENT_NO_CACHE);
        mPager.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                onListScrolled();
            }
        });
        mAdapter.rebuild();
        mEmojiLayoutParams.setEmojiListProperties(mPager);
        mEmojiCategoryPageIndicatorView = findViewById(R.id.emoji_category_page_id_view);
        mEmojiLayoutParams.setCategoryPageIdViewProperties(mEmojiCategoryPageIndicatorView);
        mEmojiCategoryPageIndicatorView.setVisibility(View.GONE); // no pages any more
        setCurrentCategory(mEmojiCategory.getCurrentCategory(), true);
        mEmojiCategoryPageIndicatorView.setColors(mColors.get(ColorType.EMOJI_CATEGORY_SELECTED), mColors.get(ColorType.STRIP_BACKGROUND));
        initialized = true;
    }

    /**
     * Called from {@link EmojiPageKeyboardView} through {@link android.view.View.OnClickListener}
     * interface to handle non-canceled touch-up events from View-based elements such as the space
     * bar.
     */
    @Override
    public void onClick(View v) {
        final Object tag = v.getTag();
        if (tag instanceof EmojiCategory.Category category) {
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS);
            {
                setCurrentCategory(category, false);
                updateEmojiCategoryPageIdView();
            }
        }
    }

    /**
     * Called from {@link EmojiPageKeyboardView} through {@link EmojiViewCallback}
     * interface to handle touch events from non-View-based elements such as Emoji buttons.
     */
    @Override
    public void onPressKey(final Key key) {
        final int code = key.getCode();
        mKeyboardActionListener.onPressKey(code, 0, 1, HapticEvent.KEY_PRESS);
    }

    /**
     * Called from {@link EmojiPageKeyboardView} through {@link EmojiViewCallback}
     * interface to handle touch events from non-View-based elements such as Emoji buttons.
     * This may be called without any prior call to {@link EmojiViewCallback#onPressKey(Key)}.
     */
    @Override
    public void onReleaseKey(final Key key) {
        addRecentKey(key);
        final int code = key.getCode();
        if (code == KeyCode.MULTIPLE_CODE_POINTS) {
            // todo: when we enter some emoticons, e.g. :-D, inline emoji search is triggered and emoji view is closed
            //  (one more instance of "emoji search should recognize emoticons", but in this case could be fixed in other ways)
            mKeyboardActionListener.onTextInput(key.getOutputText());
        } else if (code != KeyCode.UNSPECIFIED) {
            mKeyboardActionListener.onCodeInput(code, NOT_A_COORDINATE, NOT_A_COORDINATE, false);
        }
        mKeyboardActionListener.onReleaseKey(code, false);
        if (Settings.getValues().mAlphaAfterEmojiInEmojiView)
            mKeyboardActionListener.onCodeInput(KeyCode.ALPHA, NOT_A_COORDINATE, NOT_A_COORDINATE, false);
    }

    @Override
    public void onRemoveRecentsKey(Key key)
    {
        getRecentsKeyboard().removeRecentsKey(key);
    }

    private void clearRecentKeys() {
        if (RecentEmojis.get().isEmpty()) return;
        RecentEmojis.clear();
        getRecentsKeyboard().removeAllKeys();
        mAdapter.notifyRecentsChanged();
        KeyboardSwitcher.getInstance().showToast(getResources().getString(R.string.recent_emojis_cleared), true);
    }

    @Override
    public String getDescription(String emoji) {
        if (sDictionaryFacilitator == null) {
            return null;
        }

        var wordProperty = sDictionaryFacilitator.getWordProperty(EmojiParserKt.getEmojiNeutralVersion(emoji));
        if (wordProperty == null || ! wordProperty.mHasShortcuts) {
            return null;
        }

        return wordProperty.mShortcutTargets.get(0).mWord;
    }

    public void setHardwareAcceleratedDrawingEnabled(final boolean enabled) {
        if (!enabled) return;
        // TODO: Should use LAYER_TYPE_SOFTWARE when hardware acceleration is off?
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void startEmojiPalettes(final KeyVisualAttributes keyVisualAttr,
               final EditorInfo editorInfo, final KeyboardActionListener keyboardActionListener) {
        initialize();

        setupBottomRowKeyboard(editorInfo, keyboardActionListener);
        final KeyDrawParams params = new KeyDrawParams();
        params.updateParams(mEmojiLayoutParams.getBottomRowKeyboardHeight(), keyVisualAttr);
        new EmojiLayoutParams(getResources()).setEmojiListProperties(mPager); // necessary when floating
        mEmojiCategory.reloadRecents(); // in case recents changed from outside emoji keyboards
        // BoltBoard: like Gboard, always open at the top: recent emojis if there are any, else smileys
        mAdapter.rebuild();
        setCurrentCategory(getRecentsKeyboard().getSortedKeys().isEmpty()
                ? EmojiCategory.Category.SMILEYS : EmojiCategory.Category.RECENTS, true);
        updateSearchPillVisibility();
        // BoltBoard: this view is inflated lazily and may have missed the last insets dispatch,
        // which left the bottom row under the navigation bar buttons -> request insets again
        requestApplyInsets();
        setupSidePadding();
        initDictionaryFacilitator();
    }

    private void addRecentKey(Key key) {
        if (Settings.getValues().mIncognitoModeEnabled) {
            // We do not want to log recent keys while being in incognito
            return;
        }
        if (mEmojiCategory.isInRecentTab()) {
            getRecentsKeyboard().addPendingKey(key);
            return;
        }
        getRecentsKeyboard().addKeyFirst(key);
        mAdapter.notifyRecentsChanged();
    }

    private void setupBottomRowKeyboard(EditorInfo editorInfo, KeyboardActionListener keyboardActionListener) {
        MainKeyboardView keyboardView = findViewById(R.id.bottom_row_keyboard);
        keyboardView.setKeyboardActionListener(keyboardActionListener);
        PointerTracker.switchTo(keyboardView);
        KeyboardLayoutSet kls = KeyboardLayoutSet.Builder.Companion.buildEmojiClipBottomRow(getContext(), editorInfo);
        Keyboard keyboard = kls.getKeyboard(KeyboardElement.EMOJI_BOTTOM_ROW);
        keyboardView.setKeyboard(keyboard);
    }

    private void setupSidePadding() {
        final SettingsValues sv = Settings.getValues();
        final int keyboardWidth = ResourceUtils.getKeyboardWidth(getContext(), sv);
        final TypedArray keyboardAttr = getContext().obtainStyledAttributes(
                null, R.styleable.Keyboard, R.attr.keyboardStyle, R.style.Keyboard);
        final float leftPadding = keyboardAttr.getFraction(R.styleable.Keyboard_keyboardLeftPadding,
                keyboardWidth, keyboardWidth, 0f) * sv.mSidePaddingScale;
        final float rightPadding =  keyboardAttr.getFraction(R.styleable.Keyboard_keyboardRightPadding,
                keyboardWidth, keyboardWidth, 0f) * sv.mSidePaddingScale;
        keyboardAttr.recycle();
        mPager.setPadding(
                (int) leftPadding,
                mPager.getPaddingTop(),
                (int) rightPadding,
                mPager.getPaddingBottom()
        );
        mEmojiCategoryPageIndicatorView.setPadding(
                (int) leftPadding,
                mEmojiCategoryPageIndicatorView.getPaddingTop(),
                (int) rightPadding,
                mEmojiCategoryPageIndicatorView.getPaddingBottom()
        );
        // setting width does not do anything, so we have some workaround in EmojiCategoryPageIndicatorView
    }

    public void stopEmojiPalettes() {
        if (!initialized) return;
        getRecentsKeyboard().flushPendingRecentKeys();
    }

    private DynamicGridKeyboard getRecentsKeyboard() {
        return mEmojiCategory.getKeyboard(EmojiCategory.Category.RECENTS, 0);
    }

    public void setKeyboardActionListener(final KeyboardActionListener listener) {
        mKeyboardActionListener = listener;
    }

    private void updateEmojiCategoryPageIdView() {
        if (mEmojiCategoryPageIndicatorView == null) {
            return;
        }
        mEmojiCategoryPageIndicatorView.setCategoryPageId(
                mEmojiCategory.getCurrentCategoryPageCount(),
                mEmojiCategory.getCurrentCategoryPageId(), 0.0f);
    }

    /** jump the list to the start of [category] and highlight its tab */
    private void setCurrentCategory(EmojiCategory.Category category, boolean initial) {
        highlightCategory(category);
        final int position = mAdapter.getHeaderPosition(category);
        if (initial || isAnimationsDisabled()) {
            mLayoutManager.scrollToPositionWithOffset(position, 0);
        } else {
            final androidx.recyclerview.widget.LinearSmoothScroller scroller =
                    new androidx.recyclerview.widget.LinearSmoothScroller(getContext()) {
                        @Override protected int getVerticalSnapPreference() { return SNAP_TO_START; }
                    };
            scroller.setTargetPosition(position);
            mLayoutManager.startSmoothScroll(scroller);
        }
    }

    private void highlightCategory(EmojiCategory.Category category) {
        final EmojiCategory.Category oldCategory = mEmojiCategory.getCurrentCategory();
        mEmojiCategory.setCurrentCategory(category);
        if (Settings.getValues().isSecondaryStripVisible() && mTabStrip != null) {
            final View old = mTabStrip.findViewWithTag(oldCategory);
            final View current = mTabStrip.findViewWithTag(category);
            if (old instanceof ImageView)
                Settings.getValues().mColors.setColor((ImageView) old, ColorType.EMOJI_CATEGORY);
            if (current instanceof ImageView)
                Settings.getValues().mColors.setColor((ImageView) current, ColorType.EMOJI_CATEGORY_SELECTED);
        }
    }

    private boolean isAnimationsDisabled() {
        return android.provider.Settings.Global.getFloat(getContext().getContentResolver(),
                                                         android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f) == 0.0f;
    }

    public void clearKeyboardCache() {
        if (!initialized) {
            return;
        }

        mEmojiCategory.clearKeyboardCache();
        mAdapter.rebuild();
        closeDictionaryFacilitator();
    }

    private void initDictionaryFacilitator() {
        if (Settings.getValues().mShowEmojiDescriptions) {
            var locale = RichInputMethodManager.getInstance().getCurrentSubtype().getLocale();
            if (sDictionaryFacilitator == null || ! sDictionaryFacilitator.isForLocale(locale)) {
                closeDictionaryFacilitator();
                sDictionaryFacilitator = EmojiSearchActivity.createEmojiDictFacilitatorForCurrentSettings(getContext());
            }
        } else {
            closeDictionaryFacilitator();
        }
    }

    public static void closeDictionaryFacilitator() {
        if (sDictionaryFacilitator != null) {
            sDictionaryFacilitator.closeDictionaries();
            sDictionaryFacilitator = null;
        }
    }
}
