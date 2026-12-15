package io.github.teggr.storybook.utils.jobs.internal;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.JobRecovery;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AudioJobRecovery implements JobRecovery {
    @Override
    public String interruptionMessage(Map<String, Object> job) {
        return "library".equals(Values.text(job, "mode"))
                ? "The server restarted before the download finished. Check the library before retrying."
                : "The server restarted. Check the Tonie's chapters before retrying; an upload may have completed.";
    }
}
