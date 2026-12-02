package dev.teggr.storybook;

import com.codename1.components.SpanLabel;
import com.codename1.io.*;
import com.codename1.system.*;
import com.codename1.ui.*;
import com.codename1.ui.layouts.*;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.UITimer;
import java.util.*;
import java.util.List;

public class StorybookApp extends Lifecycle {
    private BrowserTools browser;
    private Api api;
    private Form form;
    private Container body, sourcePanel, destinationPanel, jobPanel, libraryPanel, header, nav, destinationColumns, characterGrid, libraryFilters, videoPreview, videoActions;
    private Label brand, videoArtwork;
    private SpanLabel message, selectedSource, review, tonieStatus;
    private TextField url, chapterTitle, search;
    private Button submit, previewButton, importButton;
    private Picker position;
    private Map<String, Object> source, destination;
    private List<Map<String, Object>> tonies = new ArrayList<>();
    private final List<Container[]> libraryRows = new ArrayList<>();
    private String tab = "tonies", selectedUrl = "", chapterDraft = "", activeId = "", lastStage = "", connectionStatus = "";
    private String searchDraft = "", librarySort = "recent", dismissedJob = "";
    private int positionDraft = -1, videoArtworkWidth;
    private boolean wide;
    private int previewGeneration, libraryGeneration, tonieGeneration, pollGeneration, authGeneration;
    private boolean polling, busy, importing, credentialsConfigured, deletingChapter, credentialsSaving, submitting, signedIn;
    private UITimer timer;
    private long nextPoll;

    @Override public void runApp() {
        browser = NativeLookup.create(BrowserTools.class);
        String origin = browser != null && browser.isSupported() ? browser.origin() : "http://localhost:8080";
        api = new Api(origin, browser);
        api.onExpired = () -> {
            showSignIn("Sign-in expired. Please sign in again.", true);
        };
        form = new Form("Storybook", new BorderLayout());
        form.getToolbar().hideToolbar();
        header = new Container(new BorderLayout());
        header.setUIID("Header");
        brand = label("storybook", "Brand");
        nav = new Container(new FlowLayout(Component.RIGHT));
        updateNavigation();
        layoutHeader();
        form.add(BorderLayout.NORTH, header);
        body = new Container(BoxLayout.y());
        body.setScrollableY(true); body.setUIID("Page");
        form.add(BorderLayout.CENTER, body);
        form.addSizeChangedListener(e -> resizeLayout());
        form.show();
        message = new SpanLabel("Connecting to your local audio library...");
        message.setUIID("Notice");
        body.add(message);
        initializeAuth();
    }
    private void initializeAuth() {
        final int current = ++authGeneration;
        body.removeAll();
        message = copy("Connecting to sign-in...", "Notice");
        body.add(message); body.revalidate();
        if (browser == null || !browser.isSupported()) {
            showSignIn("Sign-in requires the browser application.", false); return;
        }
        CN.scheduleBackgroundTask(() -> {
            String result = browser.initializeAuth();
            CN.callSerially(() -> {
                if (current != authGeneration) return;
                if ("AUTHENTICATED".equals(result)) {
                    signedIn = true; updateNavigation(); connect();
                } else if ("LOGIN".equals(result)) showSignIn("Sign in to access your library.", true);
                else showSignIn(result != null && result.startsWith("ERROR:") ? result.substring(6) : "Sign-in failed.", false);
            });
        });
    }
    private void showSignIn(String text, boolean ready) {
        signedIn = false; api.token = "";
        if (timer != null) { timer.cancel(); timer = null; }
        source = null; destination = null; tonies.clear();
        polling = false; busy = false; importing = false; submitting = false;
        if (browser != null && browser.isSupported()) browser.cancelOperations();
        updateNavigation();
        body.removeAll();
        body.add(copy("Welcome to storybook", "Hero"));
        body.add(copy(text, "Notice"));
        body.add(button(ready ? "Sign in" : "Retry sign-in", () -> {
            if (!ready) { initializeAuth(); return; }
            CN.scheduleBackgroundTask(() -> {
                String result = browser.login();
                if (result != null && result.startsWith("ERROR:"))
                    CN.callSerially(() -> showSignIn(result.substring(6), true));
            });
        }, "Primary"));
        body.revalidate();
    }
    private void logout() {
        ++authGeneration; api.invalidate(); signedIn = false;
        if (timer != null) { timer.cancel(); timer = null; }
        source = null; destination = null; tonies.clear();
        showSignIn("Signing out...", false);
        CN.scheduleBackgroundTask(() -> {
            String result = browser.logout();
            CN.callSerially(() -> showSignIn(result != null && result.startsWith("ERROR:")
                    ? result.substring(6) : "Signed out.", false));
        });
    }
    private void connect() {
        api.call("GET", "/api/config", null, (value, error) -> {
            if (error != null) {
                message.setText(error);
                body.add(button("Retry connection", this::connect, "Primary"));
                body.revalidate(); return;
            }
            api.token = Api.text(value, "token");
            credentialsConfigured = "true".equals(Api.text(value, "credentialsConfigured"));
            tab = credentialsConfigured ? "tonies" : "credentials";
            render();
            if (credentialsConfigured) loadTonies();
            pollJobs();
            if (timer != null) timer.cancel();
            timer = new UITimer(() -> { pollJobs(); checkImport(); checkAudio(); });
            timer.schedule(1500, true, form);
        });
    }
    private void switchTab(String name) {
        if (!credentialsConfigured && !"credentials".equals(name)) return;
        tab = name; render();
    }
    private void updateNavigation() {
        nav.removeAll();
        if (!signedIn) { nav.revalidate(); return; }
        nav.add(button("Tonies", () -> switchTab("tonies"), "tonies".equals(tab) ? "NavActive" : "NavButton"));
        nav.add(button("Library", () -> switchTab("library"), "library".equals(tab) ? "NavActive" : "NavButton"));
        nav.add(button("YouTube", () -> switchTab("youtube"), "youtube".equals(tab) ? "NavActive" : "NavButton"));
        nav.add(button("Sign out", this::logout, "NavButton"));
        nav.revalidate();
    }
    private boolean wideLayout() {
        return form.getWidth() >= Display.getInstance().convertToPixels(105);
    }
    private void layoutHeader() {
        header.removeAll();
        if (wide) {
            header.setLayout(new BorderLayout());
            header.add(BorderLayout.WEST, brand).add(BorderLayout.CENTER, nav);
        } else {
            header.setLayout(BoxLayout.y());
            header.add(brand).add(nav);
        }
        header.revalidate();
    }
    private void resizeLayout() {
        boolean next = wideLayout();
        if ("youtube".equals(tab) && videoArtwork != null && source != null
                && videoArtworkWidth != previewWidth(next))
            loadPreviewArtwork(videoArtwork, Api.text(source, "thumbnail"), next);
        if (next == wide) return;
        wide = next;
        layoutHeader();
        if (destinationColumns != null && destinationColumns.getParent() != null)
            destinationColumns.setLayout(wide ? new GridLayout(1, 2) : BoxLayout.y());
        if ("library".equals(tab) && libraryFilters != null && libraryFilters.getParent() != null) {
            libraryFilters.setLayout(wide ? new GridLayout(1, 2) : BoxLayout.y());
            for (Container[] row : libraryRows) layoutLibraryRow(row[0], row[1], row[2]);
        }
        if ("youtube".equals(tab) && sourcePanel != null && sourcePanel.getParent() != null) {
            sourcePanel.setLayout(wide ? new GridLayout(1, 2) : BoxLayout.y());
        }
        if (body != null) body.revalidate();
    }
    private void render() {
        updateNavigation();
        wide = wideLayout(); layoutHeader(); destinationColumns = null; characterGrid = null;
        libraryFilters = null; libraryRows.clear(); videoArtwork = null;
        body.removeAll();
        String title = "tonies".equals(tab) ? "Creative Tonies"
                : "library".equals(tab) ? "Your library"
                : "youtube".equals(tab) ? "Add from YouTube" : "Welcome to storybook";
        String subtitle = "tonies".equals(tab) ? "Choose a character, then make their next story."
                : "library".equals(tab) ? "Your saved stories, ready for another adventure."
                : "youtube".equals(tab) ? "Preview the video first, then save it for storytime."
                : "Connect your Tonie account to get started.";
        body.add(copy(title, "Hero")); body.add(copy(subtitle, "Subtitle"));
        message = copy("", "Notice");
        body.add(message);
        jobPanel = new Container(BoxLayout.y());
        body.add(jobPanel);
        if ("credentials".equals(tab)) {
            renderCredentials();
        } else if ("library".equals(tab)) {
            renderLibrary();
        } else if ("youtube".equals(tab)) {
            sourcePanel = new Container(BoxLayout.y()); body.add(sourcePanel); buildSource();
        } else if ("tonies".equals(tab)) {
            destinationPanel = new Container(BoxLayout.y()); body.add(destinationPanel); buildDestination();
        }
        body.add(copy("Your MP3s stay in your local library. Upload only audio you have permission to use.", "Footnote"));
        body.revalidate();
        lastStage = ""; nextPoll = 0; pollJobs();
    }
    private void renderCredentials() {
        Container panel = card();
        panel.add(copy(credentialsConfigured ? "Change Tonie account" : "Connect your Tonie account", "SectionTitle"));
        panel.add(copy("Your credentials are stored in plaintext on this computer.", "Body"));
        TextField username = new TextField("", "", 320, TextArea.EMAILADDR);
        TextField password = new TextField("", "", 1024, TextArea.PASSWORD);
        username.setUIID("Input"); password.setUIID("Input");
        panel.add(label("Tonie username", "FieldLabel")).add(username);
        panel.add(label("Tonie password", "FieldLabel")).add(password);
        Button save = button("Save and connect", () -> {
            if (busy || deletingChapter || credentialsSaving) { notice("Wait for the current operation to finish."); return; }
            String user = username.getText().trim(), secret = password.getText();
            if (user.length() == 0 || secret.length() == 0) { notice("Enter your username and password."); return; }
            credentialsSaving = true; tonieGeneration++;
            api.call("POST", "/api/credentials", map("username", user, "password", secret), (value, error) -> {
                credentialsSaving = false;
                password.setText("");
                if (error != null) { notice(error); return; }
                credentialsConfigured = true; destination = null; tonies.clear(); connectionStatus = "";
                switchTab("tonies"); loadTonies();
            });
        }, "Primary");
        panel.add(save);
        if (credentialsConfigured) panel.add(button("Cancel", () -> switchTab("tonies"), "Secondary"));
        body.add(panel);
    }
    private void buildSource() {
        sourcePanel.removeAll();
        sourcePanel.setLayout(wide ? new GridLayout(1, 2) : BoxLayout.y());
        Container content = card();
        content.add(copy("Bring a new story home", "SectionTitle"));
        videoPreview = new Container(BoxLayout.y());
        videoActions = new Container(new FlowLayout());
        url = new TextField(selectedUrl, "", 35, TextArea.URL);
        url.setUIID("Input");
        url.addDataChangedListener((type, index) -> {
            if (!url.getText().trim().equals(selectedUrl)) {
                selectedUrl = url.getText().trim(); previewGeneration++;
                if (source != null && source.containsKey("url")) {
                    source = null; selectedSource.setText("Link changed. Preview the video again.");
                    videoPreview.removeAll(); videoActions.removeAll(); videoArtwork = null;
                    body.revalidate();
                    updateReview();
                }
            }
        });
        previewButton = button("Preview video", this::preview, "Primary");
        Container previewAction = new Container(new FlowLayout());
        previewAction.add(previewButton);
        content.add(label("Video link", "FieldLabel")).add(url).add(previewAction);
        boolean video = source != null && source.containsKey("url");
        selectedSource = copy(!video ? "Preview a video to check its title, channel and duration."
                : sourceDescription(), "Body");
        if (video && source.containsKey("thumbnail")) {
            videoPreview.add(label("Video preview", "FieldLabel"));
            videoArtwork = new Label();
            loadPreviewArtwork(videoArtwork, Api.text(source, "thumbnail"), wide);
            videoPreview.add(videoArtwork);
        }
        content.add(videoPreview);
        content.add(selectedSource);
        if (video) {
            videoActions.add(button("Save to library", this::downloadOnly, "Secondary"));
            videoActions.add(button("Choose a Tonie", () -> switchTab("tonies"), "Primary"));
        }
        content.add(videoActions);
        sourcePanel.add(content);
        Container guidance = card();
        guidance.add(copy("A little more magic", "SectionTitle"));
        guidance.add(copy("Your audio stays in your library, ready to use again.", "Body"));
        guidance.add(copy("1. Paste a video link\n2. Check the preview\n3. Save or add to a Tonie", "Body"));
        Container guidanceColumn = new Container(BoxLayout.y());
        guidanceColumn.add(guidance); sourcePanel.add(guidanceColumn);
        body.revalidate();
    }
    private void preview() {
        String link = url.getText().trim();
        selectedUrl = link;
        int generation = ++previewGeneration;
        source = null; updateReview();
        Button requestedButton = previewButton;
        requestedButton.setEnabled(false); selectedSource.setText("Looking up video details...");
        api.call("POST", "/api/preview", map("url", link), (value, error) -> {
            requestedButton.setEnabled(true);
            if (generation != previewGeneration) return;
            if (error != null) {
                if ("youtube".equals(tab)) { selectedSource.setText(error); body.revalidate(); }
                else notice(error);
                return;
            }
            source = value; chapterDraft = Api.text(source, "title");
            if ("youtube".equals(tab)) buildSource();
        });
    }
    private String sourceDescription() {
        return Api.text(source, "title") + "\n"
                + (!Api.text(source, "creator").isEmpty() ? Api.text(source, "creator") + "  |  " : "")
                + Api.duration(Api.number(source, "duration")) + (source.containsKey("url") ? "" : "  |  Saved MP3");
    }
    private void buildDestination() {
        review = null; submit = null; chapterTitle = null; position = null;
        destinationPanel.removeAll();
        destinationColumns = new Container(wide ? new GridLayout(1, 2) : BoxLayout.y());
        Container left = new Container(BoxLayout.y());
        Container characters = card();
        characters.add(copy("Your characters", "SectionTitle"));
        tonieStatus = copy(!connectionStatus.isEmpty() ? connectionStatus : tonies.isEmpty()
                ? "Load your Creative Tonies to see available space." : "Choose a Creative Tonie.", "Body");
        characters.add(tonieStatus);
        Container accountActions = new Container(new FlowLayout());
        accountActions.add(button("Refresh", this::loadTonies, "Secondary"));
        accountActions.add(button("Account", () -> switchTab("credentials"), "Secondary"));
        characters.add(accountActions);
        characterGrid = new Container(BoxLayout.y());
        for (Map<String, Object> t : tonies) {
            String name = Api.text(t, "name");
            boolean selected = destination != null && Api.text(t, "key").equals(Api.text(destination, "key"));
            Container tile = new Container(BoxLayout.y());
            tile.setUIID(selected ? "SelectedTonie" : "TonieCard");
            Label avatar = new Label(FontImage.createMaterial(FontImage.MATERIAL_FACE,
                    UIManager.getInstance().getComponentStyle("TonieText"), 5));
            Container summary = new Container(new BorderLayout());
            summary.add(BorderLayout.WEST, avatar);
            Container characterDetails = new Container(BoxLayout.y());
            characterDetails.add(copy(name, "CardTitle"));
            int count = Api.items(t, "chapters").size();
            characterDetails.add(copy(count + (count == 1 ? " story  |  " : " stories  |  ")
                    + Api.duration(Api.number(t, "remaining")) + " free", "Body"));
            summary.add(BorderLayout.CENTER, characterDetails);
            Button choice = button(selected ? "Selected" : "Choose", () -> {
                if (destination == null || !Api.text(destination, "key").equals(Api.text(t, "key"))) positionDraft = -1;
                destination = t; buildDestination(); updateReview();
            }, selected ? "NavActive" : "Secondary");
            summary.add(BorderLayout.EAST, choice);
            tile.add(summary);
            double used = Api.number(t, "used"), total = used + Api.number(t, "remaining");
            if (total > 0) {
                Slider capacity = new Slider(); capacity.setEditable(false);
                capacity.setProgress((int) Math.max(0, Math.min(100, used * 100 / total)));
                tile.add(capacity);
            }
            tile.add(copy((int) Api.number(t, "slots") + " chapter slots available", "Footnote"));
            characterGrid.add(tile);
        }
        characters.add(characterGrid); left.add(characters);
        List<Map<String, Object>> chapters = destination == null ? new ArrayList<>() : Api.items(destination, "chapters");
        if (destination != null) {
            Container chapterCard = card();
            chapterCard.add(copy("On " + Api.text(destination, "name"), "SectionTitle"));
            if (chapters.isEmpty()) chapterCard.add(copy("No chapters yet. Yours will be the first.", "Body"));
            for (int i = 0; i < chapters.size(); i++) {
                final int index = i;
                Map<String, Object> chapter = chapters.get(i);
                Container row = new Container(new BorderLayout());
                row.setUIID("StoryRow");
                row.add(BorderLayout.CENTER, copy((i + 1) + ". " + Api.text(chapter, "title")
                        + "\n" + Api.duration(Api.number(chapter, "duration"))
                        + ("true".equals(Api.text(chapter, "transcoding")) ? "  |  Processing" : ""), "Chapter"));
                Button actions = button("Actions", () -> chapterActions(index), "Secondary");
                actions.setEnabled(!busy && !deletingChapter);
                row.add(BorderLayout.EAST, actions);
                chapterCard.add(row);
            }
            Container add = new Container(new FlowLayout());
            add.add(button("+ From library", () -> switchTab("library"), "Secondary"));
            add.add(button("+ From YouTube", () -> switchTab("youtube"), "Primary"));
            chapterCard.add(label("Add a new story", "FieldLabel")); chapterCard.add(add);
            left.add(chapterCard);
        }
        Container reviewCard = card();
        Container reviewColumn = new Container(BoxLayout.y());
        reviewColumn.add(reviewCard);
        reviewCard.add(copy("Your next story", "SectionTitle"));
        reviewCard.add(copy("Everything in one place before you upload.", "Body"));
        if (source == null || destination == null) {
            reviewCard.add(copy(source == null ? "Choose a story from your library or YouTube."
                    : "Choose a Creative Tonie for your selected story.", "Body"));
            destinationColumns.add(left).add(reviewColumn); destinationPanel.add(destinationColumns);
            body.revalidate(); return;
        }
        reviewCard.add(storyArtwork(source, 14, 14));
        reviewCard.add(copy(sourceDescription(), "CardTitle"));
        reviewCard.add(label("Destination", "FieldLabel"));
        reviewCard.add(copy(Api.text(destination, "name") + "  |  "
                + Api.duration(Api.number(destination, "remaining")) + " available", "Body"));
        chapterTitle = new TextField(chapterDraft, "", 200, TextArea.ANY);
        chapterTitle.setUIID("Input");
        chapterTitle.addDataChangedListener((type, index) -> { chapterDraft = chapterTitle.getText(); updateReview(); });
        reviewCard.add(label("Chapter title", "FieldLabel")).add(chapterTitle);
        position = new Picker(); position.setType(Display.PICKER_TYPE_STRINGS); position.setUIID("Input");
        String[] positions = new String[chapters.size() + 1];
        for (int i = 0; i < chapters.size(); i++)
            positions[i] = (i + 1) + ". Before " + Api.text(chapters.get(i), "title");
        positions[chapters.size()] = (chapters.size() + 1) + ". At the end (append)";
        position.setStrings(positions);
        int selectedPosition = positionDraft < 0 || positionDraft > chapters.size() ? chapters.size() : positionDraft;
        position.setSelectedString(positions[selectedPosition]);
        position.addActionListener(e -> { positionDraft = position.getSelectedStringIndex(); updateReview(); });
        reviewCard.add(label("Insert new chapter", "FieldLabel")).add(position);
        review = copy("", "Review"); reviewCard.add(review);
        submit = button("Download & upload", this::submit, "Primary");
        Container submitAction = new Container(new FlowLayout());
        submitAction.add(submit); reviewCard.add(submitAction);
        destinationColumns.add(left).add(reviewColumn); destinationPanel.add(destinationColumns);
        updateReview();
        body.revalidate();
    }
    private void chapterActions(int index) {
        Command remove = new Command("Delete chapter"), cancel = new Command("Cancel");
        if (Dialog.show("Chapter actions", "Choose an action.", remove, cancel) == remove) deleteChapter(index);
    }
    private void updateReview() {
        if (review == null || submit == null) return;
        boolean ready = source != null && destination != null && !busy && !importing && !deletingChapter;
        String text = "Choose audio and a Creative Tonie to continue.";
        if (source != null && destination != null) {
            boolean fits = Api.number(source, "duration") <= Api.number(destination, "remaining")
                    && Api.number(destination, "slots") > 0;
            ready &= fits;
            text = fits ? "Add \"" + (chapterTitle == null ? Api.text(source, "title") : chapterTitle.getText())
                    + "\" to " + Api.text(destination, "name") + " at position "
                    + (position.getSelectedStringIndex() + 1) + ". Existing chapters are kept."
                    : "This story does not fit. Choose a Tonie with enough remaining time and chapter slots.";
        }
        if (busy) text = "An audio job is running. You can browse your library while it finishes.";
        review.setText(text);
        submit.setText(source != null && !source.containsKey("url") ? "Upload saved MP3" : "Download & upload");
        submit.setEnabled(ready);
        body.revalidate();
    }
    private void loadTonies() {
        if (!credentialsConfigured) return;
        int generation = ++tonieGeneration;
        if ("tonies".equals(tab) && tonieStatus != null) tonieStatus.setText("Loading Creative Tonies...");
        api.call("GET", "/api/tonies", null, (value, error) -> {
            if (generation != tonieGeneration) return;
            if (error != null) {
                connectionStatus = error; destination = null; tonies.clear();
                if ("tonies".equals(tab)) buildDestination();
                else notice(error);
                return;
            }
            connectionStatus = "";
            String old = destination == null ? "" : Api.text(destination, "key");
            tonies = Api.items(value, "items"); destination = null;
            for (Map<String, Object> t : tonies) if (Api.text(t, "key").equals(old)) destination = t;
            if ("tonies".equals(tab)) {
                buildDestination();
                if (tonies.isEmpty()) tonieStatus.setText("No Creative Tonies were found for this account.");
            }
        });
    }
    private void submit() {
        if (source == null || destination == null || busy || importing || deletingChapter) return;
        String title = chapterTitle.getText().trim();
        if (title.length() == 0 || title.length() > 200) { notice("Enter a chapter title of 1-200 characters."); return; }
        if (!Dialog.show("Ready for a new story?", review.getText(), "OK, upload", "Not yet")) return;
        Map<String, Object> request = map("title", title, "tonie", Api.text(destination, "key"),
                "revision", Api.text(destination, "revision"), "position", position.getSelectedStringIndex());
        if (source.containsKey("url")) request.put("url", Api.text(source, "url"));
        else request.put("audioId", Api.text(source, "id"));
        busy = true; submitting = true; pollGeneration++; updateReview();
        api.call("POST", "/api/jobs", request, (value, error) -> {
            submitting = false;
            if (error != null) { busy = false; updateReview(); notice(error); nextPoll = 0; pollJobs(); return; }
            activeId = Api.text(value, "id"); lastStage = ""; nextPoll = 0; pollJobs();
        });
    }
    private void downloadOnly() {
        if (source == null || !source.containsKey("url") || busy || importing || deletingChapter) {
            notice("Wait for the current operation before downloading."); return;
        }
        busy = true; submitting = true; pollGeneration++;
        api.call("POST", "/api/jobs", map("mode", "library", "url", Api.text(source, "url"),
                "title", Api.text(source, "title")), (value, error) -> {
            submitting = false;
            if (error != null) { busy = false; notice(error); nextPoll = 0; pollJobs(); return; }
            activeId = Api.text(value, "id"); lastStage = ""; nextPoll = 0; pollJobs();
        });
    }
    private void deleteChapter(int index) {
        if (destination == null || busy || importing || deletingChapter) return;
        List<Map<String, Object>> chapters = Api.items(destination, "chapters");
        if (index < 0 || index >= chapters.size()) return;
        String title = Api.text(chapters.get(index), "title");
        if (!Dialog.show("Delete chapter?", "Remove \"" + title + "\" from "
                + Api.text(destination, "name") + "? Other chapters are kept.", "Delete", "Keep")) return;
        Map<String, Object> request = map("tonie", Api.text(destination, "key"),
                "revision", Api.text(destination, "revision"), "position", index);
        deletingChapter = true; buildDestination();
        api.call("POST", "/api/tonies/delete-chapter", request, (value, error) -> {
            deletingChapter = false;
            if (error != null) notice(error);
            loadTonies();
        });
    }
    private void renderLibrary() {
        Container intro = card();
        importButton = button("Import an MP3", () -> {
            if (busy || importing) { notice("Wait for the current operation to finish."); return; }
            if (browser == null || !browser.isSupported()) { notice("MP3 import is available in the web application."); return; }
            importing = true; browser.chooseMp3(api.token); notice("Choose an MP3 file (up to 250 MiB).");
        }, "Primary");
        Container controls = new Container(new FlowLayout());
        controls.add(importButton);
        controls.add(button("Stop audio", () -> {
            if (browser != null && browser.isSupported()) browser.stopAudio();
            notice("Playback stopped.");
        }, "Secondary"));
        intro.add(controls);
        search = new TextField(searchDraft, "", 200, TextArea.ANY); search.setUIID("Input");
        search.addDataChangedListener((type, index) -> searchDraft = search.getText());
        Container searchControls = new Container(BoxLayout.y());
        searchControls.add(label("Search your saved stories", "FieldLabel")).add(search);
        Container searchAction = new Container(new FlowLayout());
        searchAction.add(button("Search library", this::loadLibrary, "Secondary"));
        searchControls.add(searchAction);
        Picker sort = new Picker(); sort.setType(Display.PICKER_TYPE_STRINGS); sort.setUIID("Input");
        sort.setStrings("Recently added", "Title");
        sort.setSelectedString("title".equals(librarySort) ? "Title" : "Recently added");
        sort.addActionListener(e -> {
            librarySort = sort.getSelectedStringIndex() == 1 ? "title" : "recent";
            loadLibrary();
        });
        Container sortControls = new Container(BoxLayout.y());
        sortControls.add(label("Sort stories", "FieldLabel")).add(sort);
        libraryFilters = new Container(wide ? new GridLayout(1, 2) : BoxLayout.y());
        libraryFilters.add(searchControls).add(sortControls); intro.add(libraryFilters);
        body.add(intro); libraryPanel = new Container(BoxLayout.y()); body.add(libraryPanel); loadLibrary();
    }
    private void loadLibrary() {
        if (libraryPanel == null) return;
        String query = search == null ? "" : search.getText().trim();
        int generation = ++libraryGeneration;
        Container target = libraryPanel;
        libraryRows.clear(); target.removeAll(); target.add(copy("Loading your saved audio...", "Body")); body.revalidate();
        api.call("GET", "/api/library?q=" + Util.encodeUrl(query) + "&sort=" + librarySort, null, (value, error) -> {
            if (!"library".equals(tab) || target != libraryPanel || generation != libraryGeneration) return;
            target.removeAll();
            if (error != null) target.add(copy(error, "Notice"));
            else {
                List<Map<String, Object>> items = Api.items(value, "items");
                if (items.isEmpty()) target.add(copy(query.length() == 0
                        ? "No stories saved yet. Import an MP3, or add a YouTube story."
                        : "No stories match your search.", "Body"));
                for (Map<String, Object> audio : items) {
                    Container c = card();
                    Container details = new Container(BoxLayout.y());
                    details.add(copy(Api.text(audio, "title"), "CardTitle"));
                    String creator = Api.text(audio, "creator");
                    details.add(copy((creator.isEmpty() ? "" : creator + "  |  ")
                            + Api.duration(Api.number(audio, "duration")) + "  |  "
                            + Api.text(audio, "created").substring(0, Math.min(10, Api.text(audio, "created").length())), "Body"));
                    Container summary = new Container(new BorderLayout());
                    summary.add(BorderLayout.WEST, storyArtwork(audio, 8, 8));
                    summary.add(BorderLayout.CENTER, details);
                    Container actions = new Container(new FlowLayout());
                    actions.add(button("Listen", () -> {
                        if (browser == null || !browser.isSupported()) { notice("Playback is available in the web app."); return; }
                        browser.play(api.base + "/api/audio/" + Api.text(audio, "id"));
                        notice("Playing: " + Api.text(audio, "title") + ". Use Stop audio to finish.");
                    }, "Secondary"));
                    actions.add(button("Add to Tonie", () -> {
                        source = audio; chapterDraft = Api.text(audio, "title"); previewGeneration++; switchTab("tonies");
                    }, "Primary"));
                    actions.add(button("Actions", () -> audioActions(audio), "Secondary"));
                    layoutLibraryRow(c, summary, actions);
                    libraryRows.add(new Container[]{c, summary, actions}); target.add(c);
                }
            }
            body.revalidate();
        });
    }
    private void layoutLibraryRow(Container row, Container summary, Container actions) {
        row.removeAll();
        if (wide) {
            row.setLayout(new BorderLayout());
            row.add(BorderLayout.CENTER, summary).add(BorderLayout.EAST, actions);
        } else {
            row.setLayout(BoxLayout.y());
            row.add(summary).add(actions);
        }
    }
    private void audioActions(Map<String, Object> audio) {
        Command remove = new Command("Delete saved MP3"), cancel = new Command("Cancel");
        if (Dialog.show("Story actions", Api.text(audio, "title"), remove, cancel) == remove) deleteAudio(audio);
    }
    private void deleteAudio(Map<String, Object> audio) {
        if (busy || importing) { notice("Wait for the active operation before deleting audio."); return; }
        if (!Dialog.show("Delete saved MP3?", "Remove \"" + Api.text(audio, "title")
                + "\" from this computer? Chapters already uploaded to Tonies will not be removed.", "Delete", "Keep")) return;
        if (browser != null && browser.isSupported()) browser.stopAudio();
        api.call("DELETE", "/api/library/" + Api.text(audio, "id"), null, (value, error) -> {
            if (error != null) { notice(error); return; }
            if (source != null && Api.text(source, "id").equals(Api.text(audio, "id"))) source = null;
            loadLibrary();
        });
    }
    private void checkImport() {
        if (!importing || browser == null) return;
        String status = browser.importStatus();
        if (status.startsWith("UPLOADING")) notice("Importing MP3: " + status.substring("UPLOADING".length()) + "%");
        else if ("VALIDATING".equals(status)) notice("Checking MP3 audio and saving it to your library...");
        else if ("COMPLETE".equals(status)) { importing = false; notice("MP3 saved to your library."); loadLibrary(); }
        else if ("CANCELLED".equals(status)) { importing = false; notice("Import cancelled."); }
        else if ("AUTH_EXPIRED".equals(status)) { api.invalidate(); api.onExpired.run(); return; }
        else if (status.startsWith("ERROR:")) { importing = false; notice(status.substring(6)); }
        updateReview();
    }
    private void checkAudio() {
        if (browser == null || !browser.isSupported()) return;
        String status = browser.audioStatus();
        if ("AUTH_EXPIRED".equals(status)) { api.invalidate(); api.onExpired.run(); return; }
        if (status.startsWith("ERROR:")) notice(status.substring(6));
    }
    private void pollJobs() {
        if (polling || submitting || api.token.length() == 0 || System.currentTimeMillis() < nextPoll) return;
        polling = true;
        int generation = pollGeneration;
        api.call("GET", "/api/jobs", null, (value, error) -> {
            polling = false;
            if (generation != pollGeneration) { nextPoll = 0; pollJobs(); return; }
            if (error != null) { notice(error); return; }
            List<Map<String, Object>> list = Api.items(value, "items");
            if (list.isEmpty()) { nextPoll = System.currentTimeMillis() + 15000; return; }
            Map<String, Object> job = list.get(0);
            String id = Api.text(job, "id"), stage = Api.text(job, "stage");
            busy = !Protocol.terminal(stage); activeId = busy ? id : "";
            nextPoll = System.currentTimeMillis() + (busy ? 1000 : 15000);
            String state = id + stage + Api.text(job, "percent");
            if (!state.equals(lastStage)) {
                boolean finished = !lastStage.isEmpty() && Protocol.terminal(stage);
                lastStage = state;
                jobPanel.removeAll();
                if (Protocol.terminal(stage) && id.equals(dismissedJob)) {
                    jobPanel.setUIID("Container"); body.revalidate(); updateReview(); return;
                }
                jobPanel.setUIID("JobCard");
                Container heading = new Container(new BorderLayout());
                heading.add(BorderLayout.CENTER, copy(Api.text(job, "title") + "  |  "
                        + stage.replace('_', ' '), "JobStatus"));
                if (Protocol.terminal(stage)) heading.add(BorderLayout.EAST, button("Dismiss", () -> {
                    dismissedJob = id; jobPanel.removeAll(); jobPanel.setUIID("Container"); body.revalidate();
                }, "Secondary"));
                jobPanel.add(heading);
                int percent = (int) Api.number(job, "percent");
                if (percent >= 0 && !Protocol.terminal(stage)) jobPanel.add(copy(percent + "%", "Body"));
                if (busy) {
                    Slider progress = new Slider(); progress.setEditable(false);
                    if (percent < 0) progress.setInfinite(true); else progress.setProgress(percent);
                    jobPanel.add(progress);
                }
                if (Protocol.COMPLETE.equals(stage))
                    jobPanel.add(copy("library".equals(Api.text(job, "mode"))
                            ? "Downloaded and saved to your library."
                            : "Uploaded and chapter order verified. Tonie may still be transcoding; sync your Toniebox afterwards.", "Body"));
                if (!Api.text(job, "error").isEmpty()) jobPanel.add(copy(Api.text(job, "error"), "Notice"));
                if (!Api.text(job, "warning").isEmpty()) jobPanel.add(copy(Api.text(job, "warning"), "Notice"));
                body.revalidate(); updateReview();
                if (finished) { loadTonies(); if ("library".equals(tab)) loadLibrary(); }
            }
        });
    }
    private int previewWidth(boolean isWide) {
        int available = (isWide ? form.getWidth() / 2 : form.getWidth())
                - Display.getInstance().convertToPixels(20);
        return Math.max(1, Math.min(Display.getInstance().convertToPixels(36), available));
    }
    private void loadPreviewArtwork(Label target, String path, boolean isWide) {
        int width = previewWidth(isWide);
        videoArtworkWidth = width;
        int height = Math.max(1, width * 9 / 16);
        target.setIcon(Image.createImage(width, height, 0xf3eeea));
        loadArtwork(target, path, width, height);
    }
    private void loadArtwork(Label target, String path, int width, int height) {
        if (path == null || path.isEmpty()) return;
        api.image(path, data -> {
            if (data == null || !signedIn) return;
            try {
                target.setIcon(Image.createImage(data, 0, data.length).scaled(width, height));
                if (target.getParent() != null) target.getParent().revalidate();
            } catch (Exception ignored) {}
        });
    }
    private Label storyArtwork(Map<String, Object> item, int widthMm, int heightMm) {
        int width = Display.getInstance().convertToPixels(widthMm);
        int height = Display.getInstance().convertToPixels(heightMm);
        Image fallback = Image.createImage(width, height, 0xddd6f5);
        Graphics g = fallback.getGraphics();
        g.setColor(0xfff1d6); g.fillArc(width / 3, height / 5, width / 3, height / 3, 0, 360);
        g.setColor(0x697ab0); g.fillArc(-width / 5, height * 2 / 3, width * 7 / 5, height, 0, 360);
        String path = Api.text(item, "artwork");
        if (path.isEmpty() && item.containsKey("url")) path = Api.text(item, "thumbnail");
        Label label = new Label(fallback);
        label.setUIID("Artwork");
        loadArtwork(label, path, width, height);
        return label;
    }
    private void notice(String text) { message.setText(text); body.revalidate(); }
    private static Container card() { Container c = new Container(BoxLayout.y()); c.setUIID("Card"); return c; }
    private static Label label(String text, String uiid) { Label l = new Label(text); l.setUIID(uiid); return l; }
    private static SpanLabel copy(String text, String uiid) { SpanLabel l = new SpanLabel(text); l.setTextUIID(uiid); return l; }
    private static Button button(String text, Runnable action, String uiid) {
        Button b = new Button(text); b.setUIID(uiid); b.addActionListener(e -> action.run()); return b;
    }
    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }
}
