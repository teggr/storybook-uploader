package io.github.teggr.storybook.tonies.internal.toniebox.beans.toniebox;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.teggr.storybook.tonies.internal.toniebox.RequestHandler;

import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class CreativeTonie {
    private String id;
    private String name;
    private boolean live;
    private boolean isPrivate;
    private String imageUrl;
    private Object[] transcodingErrors;
    private boolean transcoding;
    private float secondsPresent;
    private float secondsRemaining;
    private int chaptersPresent;
    private int chaptersRemaining;
    private Chapter[] chapters;
    private String householdId;
    @JsonIgnore
    private Household household;
    @JsonIgnore
    private RequestHandler requestHandler;

    /**
     * Searchs for a chapter with given title
     *
     * @param title you're searching for
     * @return the chapter or null if not found
     */
    @JsonIgnore
    public Chapter findChapterByTitle(String title) {
        for (Chapter chapter : chapters) {
            if (StringUtils.equals(chapter.getTitle(), title)) {
                return chapter;
            }
        }
        return null;
    }

    /**
     * Deletes a chapter from the tonie
     *
     * @param chapter to be delete
     */
    @JsonIgnore
    public void deleteChapter(Chapter chapter) {
        List<Chapter> chapters = new ArrayList<>();
        for (Chapter chapterIter : this.chapters) {
            if (!StringUtils.equals(chapterIter.getId(), chapter.getId())) {
                chapters.add(chapterIter);
            }
        }
        this.chapters = chapters.toArray(new Chapter[] {});
    }

    /**
     * Uploads a file to Tonie box
     *
     * @param title of the new track
     * @param path  to the file which shall be uploaded
     * @throws IOException will be thrown if something goes wrong
     */
    @JsonIgnore
    public void uploadFile(String title, String path) throws IOException {
        requestHandler.uploadFile(this, new File(path), title);
    }

    /**
     * Save all changes to tonie
     * @throws IOException will be thrown if something goes wrong
     */
    @JsonIgnore
    public void commit() throws IOException {
        requestHandler.commitTonie(this);
    }

    /**
     * Refetch the newest updates on the tonie from the webserver
     * @throws IOException will be thrown is something goes wrong
     */
    @JsonIgnore
    public void refresh() throws IOException {
        CreativeTonie tmp = requestHandler.refreshTonie(this);
        this.setId(tmp.getId());
        this.setName(tmp.getName());
        this.setLive(tmp.isLive());
        this.setPrivate(tmp.isPrivate);
        this.setImageUrl(tmp.getImageUrl());
        this.setTranscoding(tmp.isTranscoding());
        this.setSecondsPresent(tmp.getSecondsPresent());
        this.setSecondsRemaining(tmp.getChaptersRemaining());
        this.setChaptersPresent(tmp.getChaptersPresent());
        this.setChaptersRemaining(tmp.getChaptersRemaining());
        this.setChapters(tmp.getChapters());
        this.setHouseholdId(tmp.getHouseholdId());
    }

    public CreativeTonie() {
    }

    public String getId() {
        return this.id;
    }

    public String getName() {
        return this.name;
    }

    public boolean isLive() {
        return this.live;
    }

    public boolean isPrivate() {
        return this.isPrivate;
    }

    public String getImageUrl() {
        return this.imageUrl;
    }

    public Object[] getTranscodingErrors() {
        return this.transcodingErrors;
    }

    public boolean isTranscoding() {
        return this.transcoding;
    }

    public float getSecondsPresent() {
        return this.secondsPresent;
    }

    public float getSecondsRemaining() {
        return this.secondsRemaining;
    }

    public int getChaptersPresent() {
        return this.chaptersPresent;
    }

    public int getChaptersRemaining() {
        return this.chaptersRemaining;
    }

    public Chapter[] getChapters() {
        return this.chapters;
    }

    public String getHouseholdId() {
        return this.householdId;
    }

    public Household getHousehold() {
        return this.household;
    }

    public RequestHandler getRequestHandler() {
        return this.requestHandler;
    }

    public void setId(String id) {
        this.id = id;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setLive(boolean live) {
        this.live = live;
    }

    public void setPrivate(boolean isPrivate) {
        this.isPrivate = isPrivate;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public void setTranscodingErrors(Object[] transcodingErrors) {
        this.transcodingErrors = transcodingErrors;
    }

    public void setTranscoding(boolean transcoding) {
        this.transcoding = transcoding;
    }

    public void setSecondsPresent(float secondsPresent) {
        this.secondsPresent = secondsPresent;
    }

    public void setSecondsRemaining(float secondsRemaining) {
        this.secondsRemaining = secondsRemaining;
    }

    public void setChaptersPresent(int chaptersPresent) {
        this.chaptersPresent = chaptersPresent;
    }

    public void setChaptersRemaining(int chaptersRemaining) {
        this.chaptersRemaining = chaptersRemaining;
    }

    public void setChapters(Chapter[] chapters) {
        this.chapters = chapters;
    }

    public void setHouseholdId(String householdId) {
        this.householdId = householdId;
    }

    public void setHousehold(Household household) {
        this.household = household;
    }

    public void setRequestHandler(RequestHandler requestHandler) {
        this.requestHandler = requestHandler;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) return true;
        if (!(o instanceof CreativeTonie)) return false;
        CreativeTonie other = (CreativeTonie) o;
        if (!other.canEqual((Object) this)) return false;
        if (this.isLive() != other.isLive()) return false;
        if (this.isPrivate() != other.isPrivate()) return false;
        if (this.isTranscoding() != other.isTranscoding()) return false;
        if (Float.compare(this.getSecondsPresent(), other.getSecondsPresent()) != 0) return false;
        if (Float.compare(this.getSecondsRemaining(), other.getSecondsRemaining()) != 0) return false;
        if (this.getChaptersPresent() != other.getChaptersPresent()) return false;
        if (this.getChaptersRemaining() != other.getChaptersRemaining()) return false;
        Object this$id = this.getId();
        Object other$id = other.getId();
        if (this$id == null ? other$id != null : !this$id.equals(other$id)) return false;
        Object this$name = this.getName();
        Object other$name = other.getName();
        if (this$name == null ? other$name != null : !this$name.equals(other$name)) return false;
        Object this$imageUrl = this.getImageUrl();
        Object other$imageUrl = other.getImageUrl();
        if (this$imageUrl == null ? other$imageUrl != null : !this$imageUrl.equals(other$imageUrl)) return false;
        if (!java.util.Arrays.deepEquals(this.getTranscodingErrors(), other.getTranscodingErrors())) return false;
        if (!java.util.Arrays.deepEquals(this.getChapters(), other.getChapters())) return false;
        Object this$householdId = this.getHouseholdId();
        Object other$householdId = other.getHouseholdId();
        if (this$householdId == null ? other$householdId != null : !this$householdId.equals(other$householdId)) return false;
        Object this$household = this.getHousehold();
        Object other$household = other.getHousehold();
        if (this$household == null ? other$household != null : !this$household.equals(other$household)) return false;
        Object this$requestHandler = this.getRequestHandler();
        Object other$requestHandler = other.getRequestHandler();
        if (this$requestHandler == null ? other$requestHandler != null : !this$requestHandler.equals(other$requestHandler)) return false;
        return true;
    }

    protected boolean canEqual(Object other) {
        return other instanceof CreativeTonie;
    }

    @Override
    public int hashCode() {
        int PRIME = 59;
        int result = 1;
        result = result * PRIME + (this.isLive() ? 79 : 97);
        result = result * PRIME + (this.isPrivate() ? 79 : 97);
        result = result * PRIME + (this.isTranscoding() ? 79 : 97);
        result = result * PRIME + Float.floatToIntBits(this.getSecondsPresent());
        result = result * PRIME + Float.floatToIntBits(this.getSecondsRemaining());
        result = result * PRIME + this.getChaptersPresent();
        result = result * PRIME + this.getChaptersRemaining();
        Object $id = this.getId();
        result = result * PRIME + ($id == null ? 43 : $id.hashCode());
        Object $name = this.getName();
        result = result * PRIME + ($name == null ? 43 : $name.hashCode());
        Object $imageUrl = this.getImageUrl();
        result = result * PRIME + ($imageUrl == null ? 43 : $imageUrl.hashCode());
        result = result * PRIME + java.util.Arrays.deepHashCode(this.getTranscodingErrors());
        result = result * PRIME + java.util.Arrays.deepHashCode(this.getChapters());
        Object $householdId = this.getHouseholdId();
        result = result * PRIME + ($householdId == null ? 43 : $householdId.hashCode());
        Object $household = this.getHousehold();
        result = result * PRIME + ($household == null ? 43 : $household.hashCode());
        Object $requestHandler = this.getRequestHandler();
        result = result * PRIME + ($requestHandler == null ? 43 : $requestHandler.hashCode());
        return result;
    }

    @Override
    public String toString() {
        return "CreativeTonie(id=" + this.getId() + ", name=" + this.getName() + ", live=" + this.isLive() + ", isPrivate=" + this.isPrivate() + ", imageUrl=" + this.getImageUrl() + ", transcodingErrors=" + java.util.Arrays.deepToString(this.getTranscodingErrors()) + ", transcoding=" + this.isTranscoding() + ", secondsPresent=" + this.getSecondsPresent() + ", secondsRemaining=" + this.getSecondsRemaining() + ", chaptersPresent=" + this.getChaptersPresent() + ", chaptersRemaining=" + this.getChaptersRemaining() + ", chapters=" + java.util.Arrays.deepToString(this.getChapters()) + ", householdId=" + this.getHouseholdId() + ", household=" + this.getHousehold() + ", requestHandler=" + this.getRequestHandler() + ")";
    }
}
