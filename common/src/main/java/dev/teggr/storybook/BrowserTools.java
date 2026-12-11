package dev.teggr.storybook;

import com.codename1.system.NativeInterface;

/** Browser capabilities only; application screens and networking remain Java. */
public interface BrowserTools extends NativeInterface {
    String origin();
    void chooseMp3(String token);
    void redirectToLogin();
    void signOut();
    String importStatus();
    void play(String url);
    void stopAudio();
    String audioStatus();
}
