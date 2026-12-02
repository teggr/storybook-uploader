package dev.teggr.storybook;

import com.codename1.system.NativeInterface;

public interface BrowserTools extends NativeInterface {
    String origin();
    String initializeAuth();
    String login();
    String logout();
    String accessToken(boolean refresh);
    void cancelOperations();
    void chooseMp3(String token);
    String importStatus();
    void play(String url);
    void stopAudio();
    String audioStatus();
}
