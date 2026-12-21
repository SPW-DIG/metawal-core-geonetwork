package org.fao.geonet.api.records.formatters;

import jeeves.server.context.ServiceContext;
import org.fao.geonet.GeonetContext;
import org.fao.geonet.constants.Geonet;
import org.fao.geonet.kernel.setting.SettingManager;
import org.fao.geonet.kernel.setting.Settings;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.xhtmlrenderer.pdf.ITextOutputDevice;
import org.xhtmlrenderer.pdf.ITextRenderer;
import org.xml.sax.InputSource;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GeonetworkITextUserAgentTest {
    private static final String CSS = "body { color: black; }";

    private FakeServer server;

    @Before
    public void setUp() {
        System.setProperty(GeonetworkITextUserAgent.READ_TIMEOUT_PROPERTY, "500");
    }

    @After
    public void tearDown() throws Exception {
        System.clearProperty(GeonetworkITextUserAgent.READ_TIMEOUT_PROPERTY);
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void testResourceWhichNeverAnswersTimesOut() throws Exception {
        // Accepts the connections and never answers, like the proxy seen in production.
        server = new FakeServer(false);

        long start = System.currentTimeMillis();
        InputSource css = userAgent(null).getCSSResource(server.url("/style.css")).getResourceInputSource();
        long duration = System.currentTimeMillis() - start;

        assertTrue("A resource which never answers is skipped", css == null || css.getByteStream() == null);
        assertTrue("The read timeout applies, waited " + duration + "ms", duration < 5000);
    }

    @Test
    public void testResourceIsLoadedThroughTheProxyOfTheCatalog() throws Exception {
        server = new FakeServer(true);
        ServiceContext context = contextWithProxy("localhost", server.port(), "");

        String css = read(userAgent(context).getCSSResource("http://catalog.invalid/static/style.css"));

        assertEquals(CSS, css);
        assertEquals("The request is sent to the proxy, with the absolute URL",
            "GET http://catalog.invalid/static/style.css", server.requestLines.get(0).replaceAll(" HTTP/.*", ""));
    }

    @Test
    public void testHostOfTheIgnoreListIsLoadedWithoutProxy() throws Exception {
        server = new FakeServer(true);
        // The proxy doesn't exist: the request must not go through it.
        ServiceContext context = contextWithProxy("proxy.invalid", 3128, "localhost|127.0.0.1");

        String css = read(userAgent(context).getCSSResource(server.url("/static/style.css")));

        assertEquals(CSS, css);
        assertEquals("GET /static/style.css", server.requestLines.get(0).replaceAll(" HTTP/.*", ""));
    }

    private static GeonetworkITextUserAgent userAgent(ServiceContext context) {
        return new GeonetworkITextUserAgent(new ITextOutputDevice(ITextRenderer.DEFAULT_DOTS_PER_POINT), context);
    }

    private static ServiceContext contextWithProxy(String host, int port, String ignoreHostList) {
        SettingManager settingManager = mock(SettingManager.class);
        when(settingManager.getValueAsBool(Settings.SYSTEM_PROXY_USE, false)).thenReturn(true);
        when(settingManager.getValue(Settings.SYSTEM_PROXY_HOST)).thenReturn(host);
        when(settingManager.getValue(Settings.SYSTEM_PROXY_PORT)).thenReturn(String.valueOf(port));
        when(settingManager.getValue(Settings.SYSTEM_PROXY_USERNAME)).thenReturn(null);
        when(settingManager.getValue(Settings.SYSTEM_PROXY_PASSWORD)).thenReturn(null);
        when(settingManager.getValue(Settings.SYSTEM_PROXY_IGNOREHOSTLIST)).thenReturn(ignoreHostList);
        GeonetContext geonetContext = mock(GeonetContext.class);
        when(geonetContext.getBean(SettingManager.class)).thenReturn(settingManager);
        ServiceContext context = mock(ServiceContext.class);
        when(context.getHandlerContext(Geonet.CONTEXT_NAME)).thenReturn(geonetContext);
        return context;
    }

    private static String read(org.xhtmlrenderer.resource.CSSResource resource) throws Exception {
        InputSource source = resource.getResourceInputSource();
        assertNotNull("The resource is loaded", source);
        assertNotNull("The resource is loaded", source.getByteStream());
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(source.getByteStream(), StandardCharsets.UTF_8))) {
            return reader.readLine();
        }
    }

    /**
     * HTTP server which records the request lines and answers the CSS, or never answers.
     */
    private static class FakeServer {
        private final ServerSocket socket = new ServerSocket(0);
        private final List<Socket> accepted = new CopyOnWriteArrayList<>();
        final List<String> requestLines = new CopyOnWriteArrayList<>();

        FakeServer(boolean answer) throws Exception {
            Thread acceptor = new Thread(() -> {
                try {
                    while (!socket.isClosed()) {
                        Socket client = socket.accept();
                        accepted.add(client);
                        if (answer) {
                            answer(client);
                        }
                    }
                } catch (Exception e) {
                    // Server closed
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
        }

        private void answer(Socket client) throws Exception {
            BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1));
            requestLines.add(reader.readLine());
            String line;
            do {
                line = reader.readLine();
            } while (line != null && !line.isEmpty());
            byte[] body = CSS.getBytes(StandardCharsets.UTF_8);
            OutputStream out = client.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/css\r\nContent-Length: " + body.length
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.write(body);
            out.flush();
            client.close();
        }

        int port() {
            return socket.getLocalPort();
        }

        String url(String path) {
            return "http://localhost:" + port() + path;
        }

        void close() throws Exception {
            socket.close();
            for (Socket client : accepted) {
                client.close();
            }
        }
    }
}
