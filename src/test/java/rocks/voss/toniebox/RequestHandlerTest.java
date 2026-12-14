package rocks.voss.toniebox;

import com.sun.net.httpserver.HttpServer;

import io.github.teggr.storybook.tonie.internal.toniebox.RequestHandler;
import io.github.teggr.storybook.tonie.internal.toniebox.beans.amazon.AmazonBean;
import io.github.teggr.storybook.tonie.internal.toniebox.beans.toniebox.CreativeTonie;
import io.github.teggr.storybook.tonie.internal.toniebox.beans.toniebox.JWTToken;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.junit.jupiter.api.Test;
import rocks.voss.jsonhelper.JSONHelper;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RequestHandlerTest {
    @Test
    void readsAuthenticatedResponseAndHandlesEmptyResponse() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/tonie", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"id\":\"one\",\"private\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.createContext("/empty", exchange -> {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            RequestHandler handler = new RequestHandler();
            JWTToken token = new JWTToken();
            token.setAccessToken("test-token");
            Method execute = RequestHandler.class.getDeclaredMethod(
                    "executeRequest", HttpUriRequestBase.class, JWTToken.class, Class.class);
            execute.setAccessible(true);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            CreativeTonie tonie = (CreativeTonie) execute.invoke(
                    handler, new HttpGet(base + "/tonie"), token, CreativeTonie.class);
            assertEquals("Bearer test-token", authorization.get());
            assertEquals("one", tonie.getId());
            assertTrue(tonie.isPrivate());
            assertNull(execute.invoke(handler, new HttpGet(base + "/empty"), null, null));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void preservesJsonPropertyNamesAndIgnoresInternalReferences() throws Exception {
        AmazonBean amazon = JSONHelper.createBean(AmazonBean.class,
                "{\"fileId\":\"file\",\"request\":{\"fields\":{\"x-amz-algorithm\":\"algorithm\","
                        + "\"x-amz-security-token\":\"token\"}}}");
        assertEquals("algorithm", amazon.getRequest().getFields().getXAmzAlgorithm());
        assertEquals("token", amazon.getRequest().getFields().getXAmzSecurityToken());

        CreativeTonie tonie = new CreativeTonie();
        tonie.setPrivate(true);
        tonie.setRequestHandler(new RequestHandler());
        String json = JSONHelper.getJsonString(tonie);
        assertTrue(json.contains("\"private\":true"));
        assertFalse(json.contains("requestHandler"));
        assertFalse(json.contains("household\":"));
    }
}
