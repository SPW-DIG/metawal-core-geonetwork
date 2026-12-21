package org.fao.geonet.api.records.formatters;

import jeeves.server.context.ServiceContext;
import org.fao.geonet.lib.Lib;
import org.xhtmlrenderer.pdf.ITextOutputDevice;
import org.xhtmlrenderer.pdf.ITextRenderer;
import org.xhtmlrenderer.pdf.ITextUserAgent;
import org.xhtmlrenderer.util.XRLog;

import javax.annotation.Nullable;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;

/**
 * User agent of the PDF renderer which loads the resources (CSS, images) like the rest of the catalog.
 * <ul>
 * <li>The connections use the proxy configuration of the catalog (host, port, credentials and ignore
 * host list), not only the JVM proxy properties.</li>
 * <li>The connections have a timeout. The default user agent opens connections without timeout: a
 * resource which never answers (eg. a proxy not answering to a CONNECT) blocks the request, and
 * everything it holds, forever.</li>
 * </ul>
 * The timeouts, in milliseconds, can be changed with the system properties
 * {@value #CONNECT_TIMEOUT_PROPERTY} and {@value #READ_TIMEOUT_PROPERTY}.
 */
class GeonetworkITextUserAgent extends ITextUserAgent {
    static final String CONNECT_TIMEOUT_PROPERTY = "geonetwork.formatter.pdf.connectTimeout";
    static final String READ_TIMEOUT_PROPERTY = "geonetwork.formatter.pdf.readTimeout";
    private static final int DEFAULT_CONNECT_TIMEOUT = 10000;
    private static final int DEFAULT_READ_TIMEOUT = 30000;

    @Nullable
    private final ServiceContext context;

    /**
     * @param context the context used to read the proxy configuration of the catalog. Without it,
     *                only the JVM proxy properties apply.
     */
    GeonetworkITextUserAgent(ITextOutputDevice outputDevice, @Nullable ServiceContext context) {
        super(outputDevice);
        this.context = context;
    }

    /**
     * A PDF renderer loading its resources with this user agent.
     */
    static ITextRenderer createRenderer(ServiceContext context) {
        ITextOutputDevice outputDevice = new ITextOutputDevice(ITextRenderer.DEFAULT_DOTS_PER_POINT);
        return new ITextRenderer(ITextRenderer.DEFAULT_DOTS_PER_POINT, ITextRenderer.DEFAULT_DOTS_PER_PIXEL,
            outputDevice, new GeonetworkITextUserAgent(outputDevice, context));
    }

    /**
     * Open a connection with the proxy configuration of the catalog and the timeouts. The connection
     * is not connected yet.
     *
     * @param context the context used to read the proxy configuration of the catalog. Without it,
     *                only the JVM proxy properties apply.
     */
    static URLConnection openConnection(@Nullable ServiceContext context, URL url) throws IOException {
        URLConnection connection = context != null ? Lib.net.setupProxy(context, url) : url.openConnection();
        connection.setConnectTimeout(Integer.getInteger(CONNECT_TIMEOUT_PROPERTY, DEFAULT_CONNECT_TIMEOUT));
        connection.setReadTimeout(Integer.getInteger(READ_TIMEOUT_PROPERTY, DEFAULT_READ_TIMEOUT));
        return connection;
    }

    @Override
    protected URLConnection openConnection(String uri) throws IOException {
        URLConnection connection = openConnection(context, new URL(uri));
        if (connection instanceof HttpURLConnection) {
            connection = onHttpConnection((HttpURLConnection) connection);
        }
        return connection;
    }

    /**
     * Same as the parent, but the connection to the new location of a redirect is opened with the
     * proxy configuration and the timeouts too.
     */
    @Override
    protected URLConnection onHttpConnection(HttpURLConnection origin) throws IOException {
        if (needsRedirect(origin.getResponseCode())) {
            String location = origin.getHeaderField("Location");
            if (origin.getInstanceFollowRedirects() && location != null) {
                XRLog.load("Connection is redirected to: " + location);
                return openConnection(context, new URL(origin.getURL(), location));
            }
            XRLog.load("Redirect is required but not allowed to: " + location);
        }
        return origin;
    }
}
