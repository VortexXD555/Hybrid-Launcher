package git.vortex.hybridlauncher.authenticator;

import androidx.annotation.NonNull;

import git.vortex.hybridlauncher.authenticator.listener.LoginListener;
import git.vortex.hybridlauncher.authenticator.accounts.Account;

public interface BackgroundLogin {
    void createAccount(@NonNull LoginListener loginListener, String code);
    void refreshAccount(@NonNull LoginListener loginListener, Account account);
    interface Creator {
        BackgroundLogin create();
    }
}
