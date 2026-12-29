package git.artdeell.mojo.fragments;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.listener.LoginListener;

/**
 * Custom authlib-injector server login: server URL + username + password.
 * The credentials are packed into the BackgroundLogin "code" string
 * (server, username and password separated by newlines) — see
 * AuthlibBackgroundLogin for the Yggdrasil-style flow.
 */
public class AuthlibLoginFragment extends Fragment implements LoginListener {
    public static final String TAG = "AUTHLIB_LOGIN_FRAGMENT";

    private EditText mServerEditText;
    private EditText mUsernameEditText;
    private EditText mPasswordEditText;

    public AuthlibLoginFragment() {
        super(R.layout.fragment_login_authlib);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mServerEditText = view.findViewById(R.id.authlib_edit_server);
        mUsernameEditText = view.findViewById(R.id.authlib_edit_username);
        mPasswordEditText = view.findViewById(R.id.authlib_edit_password);

        view.findViewById(R.id.authlib_login_button).setOnClickListener(v -> {
            String server = mServerEditText.getText().toString().trim();
            String username = mUsernameEditText.getText().toString().trim();
            String password = mPasswordEditText.getText().toString();
            if (TextUtils.isEmpty(server) || TextUtils.isEmpty(username)) {
                Tools.dialog(requireContext(), "Missing details",
                        "Enter the auth server URL and your username.");
                return;
            }
            String code = server + "\n" + username + "\n" + password;
            AuthType.AUTHLIB.createAuth().createAccount(this, code);
        });
    }

    @Override
    public void onLoginDone(Account account) {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), MainMenuFragment.class, MainMenuFragment.TAG, null);
    }

    @Override
    public void onLoginError(Throwable errorMessage) {
        if (!isAdded()) return;
        String message = errorMessage.getMessage() != null
                ? errorMessage.getMessage() : errorMessage.toString();
        Tools.dialog(requireContext(), "Login failed", message);
    }

    @Override
    public void onLoginProgress(int step) {
    }

    @Override
    public void setMaxLoginProgress(int max) {
    }
}
