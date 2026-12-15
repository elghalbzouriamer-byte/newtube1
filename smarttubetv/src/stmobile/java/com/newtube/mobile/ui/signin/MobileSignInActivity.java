package com.newtube.mobile.ui.signin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.SignInView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.MobileActivity;

/**
 * Touch device-code sign-in screen (guided-onboarding flow).
 * States: LOADING, READY, WAITING, SUCCESS, ERROR.
 */
public class MobileSignInActivity extends MobileActivity implements SignInView {

    private enum State { LOADING, READY, WAITING, SUCCESS, ERROR }

    private static final long SUCCESS_LINGER_MS = 1_400;

    private YTSignInPresenter mSignInPresenter;

    private ProgressBar mProgress;
    private View mErrorContainer;
    private TextView mErrorView;
    private TextView mErrorDetailView;
    private MaterialButton mRetryButton;
    private View mContent;
    private MaterialCardView mCodeCard;
    private TextView mCodeView;
    private TextView mUrlView;
    private MaterialButton mOpenButton;
    private View mWaitingContainer;
    private TextView mWaitingCodeView;
    private MaterialButton mReopenButton;
    private View mSuccessContainer;
    private ImageButton mBackButton;

    private State mState = State.LOADING;
    private boolean mResumed;
    private boolean mFinishScheduled;

    private String mUserCode;
    private String mSignInUrl;
    /** The QR/full URL (code pre-filled); falls back to {@link #mSignInUrl} when absent. */
    private String mFullSignInUrl;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (true) {
            finish();
            return;
        }

        setContentView(R.layout.activity_mobile_signin);

        bindViews();

        mBackButton.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        mCodeCard.setOnClickListener(v -> copyCodeToClipboard());
        mWaitingCodeView.setOnClickListener(v -> copyCodeToClipboard());
        mUrlView.setOnClickListener(v -> openSignInUrl());
        mOpenButton.setOnClickListener(v -> openSignInUrl());
        mReopenButton.setOnClickListener(v -> openSignInUrl());
        mRetryButton.setOnClickListener(v -> restartSignIn());

        mSignInPresenter = YTSignInPresenter.instance(this);
        mSignInPresenter.setView(this);
        mSignInPresenter.onViewInitialized();
    }

    private void bindViews() {
        mProgress = findViewById(R.id.mobile_signin_progress);
        mErrorContainer = findViewById(R.id.mobile_signin_error_container);
        mErrorView = findViewById(R.id.mobile_signin_error);
        mErrorDetailView = findViewById(R.id.mobile_signin_error_detail);
        mRetryButton = findViewById(R.id.mobile_signin_retry_button);
        mContent = findViewById(R.id.mobile_signin_content);
        mCodeCard = findViewById(R.id.mobile_signin_code_card);
        mCodeView = findViewById(R.id.mobile_signin_code);
        mUrlView = findViewById(R.id.mobile_signin_url);
        mOpenButton = findViewById(R.id.mobile_signin_open_button);
        mWaitingContainer = findViewById(R.id.mobile_signin_waiting_container);
        mWaitingCodeView = findViewById(R.id.mobile_signin_waiting_code);
        mReopenButton = findViewById(R.id.mobile_signin_reopen_button);
        mSuccessContainer = findViewById(R.id.mobile_signin_success_container);
        mBackButton = findViewById(R.id.mobile_signin_back);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mResumed = true;

        if (mState == State.SUCCESS) {
            scheduleFinish();
        }
    }

    @Override
    protected void onPause() {
        mResumed = false;
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
    }

    @Override
    protected boolean onThemeChanged(int night) {
        return recolourInPlace(night) || super.onThemeChanged(night);
    }

    @Override
    protected void onDestroy() {
        MobileSignInKeepaliveService.stop(this);

        if (mSignInPresenter != null && mSignInPresenter.getView() == this) {
            mSignInPresenter.onViewDestroyed();
        }

        super.onDestroy();
    }

    // ---------------------------------------------------------------------------------
    // SignInView
    // ---------------------------------------------------------------------------------

    @Override
    public void showCode(String userCode, String signInUrl) {
        showCode(userCode, signInUrl, null);
    }

    @Override
    public void showCode(String userCode, String signInUrl, String fullSignInUrl) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }

            if (TextUtils.isEmpty(signInUrl)) {
                showError(userCode);
                return;
            }

            mUserCode = userCode;
            mSignInUrl = signInUrl;
            mFullSignInUrl = !TextUtils.isEmpty(fullSignInUrl) ? fullSignInUrl : signInUrl;

            mCodeView.setText(userCode);
            mWaitingCodeView.setText(userCode);
            mUrlView.setText(signInUrl);

            applyState(State.READY);
        });
    }

    @Override
    public void showSuccess() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || mState == State.SUCCESS) {
                return;
            }

            MobileSignInKeepaliveService.stop(this);
            applyState(State.SUCCESS);

            try {
                Intent intent = new Intent(this, MobileSignInActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
            } catch (Exception e) {
                // Not fatal: worst case the user returns manually.
            }

            if (mResumed) {
                scheduleFinish();
            }
        });
    }

    @Override
    public void close() {
        runOnUiThread(this::finish);
    }

    // ---------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------

    private void applyState(State state) {
        mState = state;

        mProgress.setVisibility(state == State.LOADING ? View.VISIBLE : View.GONE);
        mContent.setVisibility(state == State.READY ? View.VISIBLE : View.GONE);
        mWaitingContainer.setVisibility(state == State.WAITING ? View.VISIBLE : View.GONE);
        mSuccessContainer.setVisibility(state == State.SUCCESS ? View.VISIBLE : View.GONE);
        mErrorContainer.setVisibility(state == State.ERROR ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        MobileSignInKeepaliveService.stop(this);
        applyState(State.ERROR);
        mErrorView.setText(R.string.mobile_signin_error);
        mErrorDetailView.setText(message);
        mErrorDetailView.setVisibility(!TextUtils.isEmpty(message) ? View.VISIBLE : View.GONE);
    }

    private void scheduleFinish() {
        if (mFinishScheduled) {
            return;
        }
        mFinishScheduled = true;

        Utils.postDelayed(this::finish, SUCCESS_LINGER_MS);
    }

    private void restartSignIn() {
        applyState(State.LOADING);

        mUserCode = null;
        mSignInUrl = null;
        mFullSignInUrl = null;

        if (mSignInPresenter != null) {
            mSignInPresenter.onViewInitialized();
        }
    }

    private void copyCodeToClipboard() {
        if (TextUtils.isEmpty(mUserCode)) {
            return;
        }

        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.mobile_signin_title), mUserCode));
            MessageHelpers.showMessage(this, R.string.mobile_signin_code_copied);
        }
    }

    private void openSignInUrl() {
        String url = !TextUtils.isEmpty(mFullSignInUrl) ? mFullSignInUrl : mSignInUrl;
        if (TextUtils.isEmpty(url)) {
            return;
        }

        Utils.openLinkInBrowserTab(this, url);

        MobileSignInKeepaliveService.start(this);

        if (mState == State.READY) {
            applyState(State.WAITING);
        }
    }
}
