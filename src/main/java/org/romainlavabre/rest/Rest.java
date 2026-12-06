package org.romainlavabre.rest;

import kong.unirest.core.Unirest;
import kong.unirest.core.UnirestInstance;

/**
 * @author Romain Lavabre <romainlavabre98@gmail.com>
 */
public class Rest {

    private static volatile UnirestInstance withoutCookieJar;


    /**
     * The requests go through the global Unirest instance. Its cookie jar is on by default: a cookie a server set is
     * sent back on every later request to that server, whoever makes it.
     */
    public static RequestBuilder builder() {
        return new RequestBuilderImpl();
    }


    /**
     * The requests go through an instance without cookie jar: a cookie a server sets is only read from the response
     * ({@link Response#getHeaders(String)} with Set-Cookie), never sent back unless the caller adds it. For a client
     * acting on behalf of several accounts on the same server. The connect timeout is Unirest's default one, the global
     * configuration does not apply: give each request its {@link RequestBuilder#timeout}.
     *
     * @since 3.3.0
     */
    public static RequestBuilder builderWithoutCookieJar() {
        return new RequestBuilderImpl( instanceWithoutCookieJar() );
    }


    private static UnirestInstance instanceWithoutCookieJar() {
        if ( withoutCookieJar == null ) {
            synchronized ( Rest.class ) {
                if ( withoutCookieJar == null ) {
                    UnirestInstance instance = Unirest.spawnInstance();
                    instance.config().enableCookieManagement( false );

                    withoutCookieJar = instance;
                }
            }
        }

        return withoutCookieJar;
    }
}
