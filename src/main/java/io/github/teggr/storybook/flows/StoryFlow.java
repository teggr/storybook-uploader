package io.github.teggr.storybook.flows;

import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import io.github.teggr.storybook.utils.problems.Problem;
import io.github.teggr.storybook.youtube.media.MediaTools;

public final class StoryFlow {
    private static final String ATTRIBUTE = StoryFlow.class.getName() + ".flows";
    private static final int MAX_FLOWS = 32;

    public final String id = UUID.randomUUID().toString();
    public volatile MediaTools.Preview preview;
   public  long previewGeneration;
   public  volatile String audioId = "";
   public  volatile String tonie = "";
   public  volatile String dismissedJob = "";
   public  volatile String youtubeJobId = "";
   public  volatile boolean importCompleted;

   public  static StoryFlow create(HttpSession session) {
        synchronized (session) {
            Map<String, StoryFlow> flows = flows(session).entries;
            while (flows.size() >= MAX_FLOWS) flows.remove(flows.keySet().iterator().next());
            StoryFlow flow = new StoryFlow();
            flows.put(flow.id, flow);
            return flow;
        }
    }

    public static StoryFlow require(HttpSession session, String id) {
        synchronized (session) {
            StoryFlow flow = flows(session).entries.get(id);
            if (flow == null) throw new Problem(410, "This page has expired. Start a new story.");
            return flow;
        }
    }

    private static Store flows(HttpSession session) {
        Object existing = session.getAttribute(ATTRIBUTE);
        if (existing instanceof Store store) return store;
        if (existing != null) throw new IllegalStateException("Invalid story flow session state.");
        Store flows = new Store();
        session.setAttribute(ATTRIBUTE, flows);
        return flows;
    }

    private static final class Store {
        private final Map<String, StoryFlow> entries = new LinkedHashMap<>();
    }
}
