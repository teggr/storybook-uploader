package io.github.teggr.storybook.tonies;

import java.io.IOException;

import io.github.teggr.storybook.tonies.internal.ToniesAccount;

public interface ToniesAccounts {

    boolean configured();

    ToniesAccount get() throws IOException;

    void save(String username, String password) throws IOException;

}