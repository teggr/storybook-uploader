package io.github.teggr.storybook.tonie.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import org.springframework.stereotype.Service;

import io.github.teggr.storybook.tonie.Tonies;
import io.github.teggr.storybook.tonie.internal.toniebox.TonieHandler;
import io.github.teggr.storybook.tonie.internal.toniebox.beans.toniebox.*;
import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;
import io.github.teggr.storybook.youtube.media.MediaTools.Progress;

@Service
public class TonieService implements Tonies {
    private Credentials credentials;
    public TonieService() {}
    public TonieService(Credentials credentials) { this.credentials = credentials; }
    public void setCredentials(Credentials credentials) { this.credentials = credentials; }
    /** (non-Javadoc)
     * @see io.github.teggr.storybook.tonie.Tonies#list()
     */
    @Override
    public List<Map<String, Object>> list() throws Exception {
        return connected(handler -> {
            List<Map<String, Object>> result = new ArrayList<>();
            for (CreativeTonie t : all(handler)) result.add(view(t));
            return result;
        });
    }
    /** (non-Javadoc)
     * @see io.github.teggr.storybook.tonie.Tonies#destination(java.lang.String)
     */
    @Override
    public Map<String, Object> destination(String key) throws Exception {
        return connected(handler -> view(find(handler, key)));
    }

    @Override
    public void checkCapacity(String key, String revision, int position, double duration) throws Exception {
        Map<String, Object> tonie = destination(key);
        if (!Objects.equals(tonie.get("revision"), revision))
            throw new Problem(409, "The Tonie's chapters changed. Refresh and review.");
        if (((Number) tonie.get("slots")).intValue() <= 0
                || duration > ((Number) tonie.get("remaining")).doubleValue())
            throw new Problem(409, "This Tonie does not have enough chapter or audio capacity.");
        if (position > ((List<?>) tonie.get("chapters")).size())
            throw new Problem(409, "The selected position is no longer valid.");
    }
    /** (non-Javadoc)
     * @see io.github.teggr.storybook.tonie.Tonies#deleteChapter(java.lang.String, java.lang.String, int)
     */
    @Override
    public Map<String, Object> deleteChapter(String key, String revision, int index) throws Exception {
        return connected(handler -> view(commitRemoval(find(handler, key), revision, index, () -> find(handler, key))));
    }
    public interface FreshTonie { CreativeTonie get() throws Exception; }
    public static CreativeTonie commitRemoval(CreativeTonie tonie, String revision, int index, FreshTonie refresh) throws Exception {
        tonie.setChapters(remove(tonie, revision, index));
        String expected = revision(tonie);
        try {
            tonie.commit();
            CreativeTonie actual = refresh.get();
            if (!expected.equals(revision(actual))) throw new IOException("The remaining chapters could not be verified.");
            return actual;
        } catch (Exception e) {
            throw new IOException("Chapter deletion may have succeeded. Refresh the Tonie and check its chapters before retrying.", e);
        }
    }
   public  static Chapter[] remove(CreativeTonie tonie, String expected, int index) {
        if (!revision(tonie).equals(expected)) throw new Problem(409, "The Tonie's chapters changed. Refresh and review.");
        Chapter[] original = chapters(tonie);
        if (index < 0 || index >= original.length) throw new Problem(400, "Choose a valid chapter.");
        List<Chapter> result = new ArrayList<>(Arrays.asList(original));
        result.remove(index);
        return result.toArray(Chapter[]::new);
    }
   /** (non-Javadoc)
 * @see io.github.teggr.storybook.tonie.Tonies#upload(java.lang.String, java.lang.String, int, java.lang.String, java.nio.file.Path, double, io.github.teggr.storybook.youtube.media.MediaTools.Progress)
 */
@Override
public  void upload(String key, String revision, int position, String title, Path file,
                double duration, MediaTools.Progress progress) throws Exception {
        connected(handler -> {
            CreativeTonie tonie = find(handler, key);
            validate(tonie, revision, position, duration);
            Chapter[] original = chapters(tonie);
            tonie.setChapters(original);
            progress.update("UPLOADING", -1);
            tonie.uploadFile(title, file.toString());
            // uploadFile stages an object in storage; it does not yet commit the chapter list.
            CreativeTonie fresh = find(handler, key);
            validate(fresh, revision, position, duration);
            Chapter[] appended = chapters(tonie);
            if (appended.length != original.length + 1)
                throw new IOException("Upload returned an unexpected chapter list. Check the Tonie before retrying.");
            Chapter added = appended[appended.length - 1];
            tonie.setChapters(insert(original, added, position));
            progress.update("COMMITTING", -1);
            tonie.commit();
            progress.update("VERIFYING", -1);
            Chapter[] actual = chapters(find(handler, key));
            if (actual.length != original.length + 1 || !title.equals(actual[position].getTitle()))
                throw new IOException("The upload was committed but its chapter position could not be verified. Refresh the Tonie before retrying.");
            for (int i = 0; i < original.length; i++) {
                if (!Objects.equals(original[i].getId(), actual[i < position ? i : i + 1].getId()))
                    throw new IOException("The Tonie's chapters changed while saving. Refresh and check its order before retrying.");
            }
            return null;
        });
    }
    public static Chapter[] insert(Chapter[] existing, Chapter added, int position) {
        if (position < 0 || position > existing.length) throw new Problem(400, "Invalid chapter position.");
        List<Chapter> result = new ArrayList<>(Arrays.asList(existing));
        result.add(position, added);
        return result.toArray(Chapter[]::new);
    }
    public static void validate(CreativeTonie t, String expected, int position, double duration) {
        if (!revision(t).equals(expected)) throw new Problem(409, "The Tonie's chapters changed. Refresh and review your insertion position.");
        if (position < 0 || position > chapters(t).length) throw new Problem(400, "Choose a valid insertion position.");
        if (t.getChaptersRemaining() <= 0) throw new Problem(409, "This Creative Tonie has no chapter slots remaining.");
        if (!Double.isFinite(duration) || duration <= 0) throw new Problem(400, "Audio duration is unknown.");
        if (duration > t.getSecondsRemaining()) throw new Problem(409, "This audio is longer than the Tonie's remaining capacity.");
    }
   public  static String revision(CreativeTonie t) {
        StringBuilder text = new StringBuilder();
        for (Chapter c : chapters(t)) text.append(c.getId()).append('\0').append(c.getFile())
                .append('\0').append(c.getTitle()).append('\n');
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static Chapter[] chapters(CreativeTonie t) { return t.getChapters() == null ? new Chapter[0] : t.getChapters(); }
    private static Map<String, Object> view(CreativeTonie t) {
        List<Map<String, Object>> cs = new ArrayList<>();
        for (Chapter c : chapters(t)) cs.add(Map.of("title", Objects.toString(c.getTitle(), ""),
                "duration", c.getSeconds(), "transcoding", c.isTranscoding()));
        return Map.of("key", t.getHouseholdId() + ":" + t.getId(), "name", Objects.toString(t.getName(), "Creative Tonie"),
                "image", Objects.toString(t.getImageUrl(), ""), "remaining", t.getSecondsRemaining(),
                "used", t.getSecondsPresent(), "slots", t.getChaptersRemaining(), "chapters", cs, "revision", revision(t));
    }
    private static List<CreativeTonie> all(TonieHandler handler) throws IOException {
        List<CreativeTonie> result = new ArrayList<>();
        for (Household h : handler.getHouseholds()) result.addAll(handler.getCreativeTonies(h));
        return result;
    }
    private static CreativeTonie find(TonieHandler h, String key) throws IOException {
        return all(h).stream().filter(t -> (t.getHouseholdId() + ":" + t.getId()).equals(key)).findFirst()
                .orElseThrow(() -> new Problem(404, "Creative Tonie no longer exists."));
    }
    private interface SessionCall<T> { T run(TonieHandler handler) throws Exception; }
    public TonieHandler newHandler() { return new TonieHandler(); }
    private <T> T connected(SessionCall<T> call) throws Exception {
        if (credentials == null) throw new IllegalStateException("Credential store is not configured.");
        Credentials.Account account = credentials.get();
        TonieHandler handler = newHandler();
        try { handler.login(account.username(), account.password()); }
        catch (IOException e) { throw new IOException("Could not connect to Tonie. Check your credentials or connection, then retry."); }
        try { return call.run(handler); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IOException("Tonie could not load your account data. Check your credentials and retry; Tonie may also be unavailable or have returned an unexpected response.");
        }
        finally {
            try { handler.disconnect(); }
            catch (IOException e) { System.err.println("Warning: Tonie logout failed (" + e.getClass().getSimpleName() + ")."); }
        }
    }
}
