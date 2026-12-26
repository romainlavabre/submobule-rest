package org.romainlavabre.rest;

import com.google.gson.GsonBuilder;
import kong.unirest.core.*;
import org.romainlavabre.rest.fix.LocalDateTimeTypeAdapter;
import org.romainlavabre.rest.fix.ZonedDateTimeTypeAdapter;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * @author Romain Lavabre <romainlavabre98@gmail.com>
 */
public class RequestBuilderImpl implements RequestBuilder {

    protected HttpRequestWithBody requestWithBody;
    protected RequestBodyEntity   requestBodyEntity;
    protected MultipartBody       multipartBody;
    // Null: the request timeout of the global Unirest configuration
    protected Duration            timeout;
    // Null: the global Unirest instance, its configuration and its cookie jar
    protected final UnirestInstance instance;


    public RequestBuilderImpl() {
        this( null );
    }


    /**
     * @param instance the Unirest instance the requests go through, null for the global one
     * @since 3.3.0
     */
    protected RequestBuilderImpl( final UnirestInstance instance ) {
        this.instance = instance;
    }


    @Override
    public RequestBuilder init( final String method, final String url ) {
        return request( method, url );
    }


    @Override
    public RequestBuilder request( String method, String url ) {
        this.requestWithBody = open( method, url );

        return this;
    }


    @Override
    public RequestBuilder get( String url ) {
        this.requestWithBody = open( RequestBuilder.GET, url );

        return this;
    }


    @Override
    public RequestBuilder post( String url ) {
        this.requestWithBody = open( RequestBuilder.POST, url );

        return this;
    }


    @Override
    public RequestBuilder put( String url ) {
        this.requestWithBody = open( RequestBuilder.PUT, url );

        return this;
    }


    @Override
    public RequestBuilder patch( String url ) {
        this.requestWithBody = open( RequestBuilder.PATCH, url );

        return this;
    }


    @Override
    public RequestBuilder delete( String url ) {
        this.requestWithBody = open( RequestBuilder.DELETE, url );

        return this;
    }


    @Override
    public RequestBuilder options( String url ) {
        this.requestWithBody = open( RequestBuilder.OPTIONS, url );

        return this;
    }


    @Override
    public RequestBuilder withBasicAuth( String username, String password ) {
        addHeader( "Authorization", "Basic " + Base64.getEncoder().encodeToString( String.valueOf( username + ":" + password ).getBytes() ) );

        return this;
    }


    @Override
    public RequestBuilder withBearerToken( String token ) {
        addHeader( "Authorization", "Bearer " + token );

        return this;
    }


    @Override
    public RequestBuilder withXApiKey( String apiKey ) {
        addHeader( "X-Api-Key", apiKey );

        return this;
    }


    @Override
    public RequestBuilder routeParam( final String param, final String value ) {
        this.requestWithBody.routeParam( param, value );

        return this;
    }


    @Override
    public RequestBuilder queryString( final String key, final String value ) {
        this.requestWithBody.queryString( key, value );

        return this;
    }


    @Override
    public RequestBuilder field( final String key, final String value ) {
        if ( this.multipartBody == null ) {
            this.multipartBody = this.requestWithBody.field( key, value );
        } else {
            this.multipartBody.field( key, value );
        }

        return this;
    }


    @Override
    public RequestBuilder field( final String key, final File value ) {
        if ( this.multipartBody == null ) {
            this.multipartBody = this.requestWithBody.field( key, value );
        } else {
            this.multipartBody.field( key, value );
        }

        return this;
    }


    @Override
    public RequestBuilder field( final String key, final Collection value ) {
        if ( this.multipartBody == null ) {
            this.multipartBody = this.requestWithBody.field( key, value );
        } else {
            this.multipartBody.field( key, value );
        }

        return this;
    }


    @Override
    public RequestBuilder jsonBody( final Map< String, Object > json ) {
        this.requestBodyEntity = this.requestWithBody.body(
                (
                        new GsonBuilder()
                                .registerTypeAdapter( LocalDateTime.class, new LocalDateTimeTypeAdapter() )
                                .registerTypeAdapter( ZonedDateTime.class, new ZonedDateTimeTypeAdapter() )
                                .serializeNulls()
                                .create()
                ).toJson( json )
        );

        this.inContentType( RequestBuilder.JSON );

        return this;
    }


    @Override
    public RequestBuilder jsonBody( final List< Object > json ) {
        this.requestBodyEntity = this.requestWithBody.body(
                (
                        new GsonBuilder()
                                .registerTypeAdapter( LocalDateTime.class, new LocalDateTimeTypeAdapter() )
                                .registerTypeAdapter( ZonedDateTime.class, new ZonedDateTimeTypeAdapter() )
                                .serializeNulls()
                                .create()
                ).toJson( json )
        );

        this.inContentType( RequestBuilder.JSON );

        return this;
    }


    @Override
    public RequestBuilder plainTextBody( String plainText ) {
        this.requestBodyEntity = this.requestWithBody.body( plainText );

        this.inContentType( RequestBuilder.PLAIN_TEXT );

        return this;
    }


    @Override
    public RequestBuilder body( final byte[] content, final String contentType ) {
        this.requestBodyEntity = this.requestWithBody.body( content );

        this.inContentType( contentType );

        return this;
    }


    @Override
    public RequestBuilder body( final InputStream content, final String contentType ) {
        this.requestBodyEntity = this.requestWithBody.body( content );

        this.inContentType( contentType );

        return this;
    }


    @Override
    public RequestBuilder timeout( final Duration timeout ) {
        this.timeout = timeout;

        return this;
    }


    @Override
    public RequestBuilder inContentType( final String contentType ) {
        if ( this.multipartBody != null ) {
            this.multipartBody.contentType( contentType );
        } else if ( this.requestBodyEntity != null ) {
            this.requestBodyEntity.contentType( contentType );
        } else {
            this.requestWithBody.contentType( contentType );
        }

        return this;
    }


    @Override
    public RequestBuilder addHeader( final String header, final String value ) {
        if ( this.multipartBody != null ) {
            this.multipartBody.header( header, value );
        } else if ( this.requestBodyEntity != null ) {
            this.requestBodyEntity.header( header, value );
        } else {
            this.requestWithBody.header( header, value );
        }

        return this;
    }


    @Override
    public RequestBuilder addHeader( final String header, final Integer value ) {
        if ( this.multipartBody != null ) {
            this.multipartBody.header( header, value.toString() );
        } else if ( this.requestBodyEntity != null ) {
            this.requestBodyEntity.header( header, value.toString() );
        } else {
            this.requestWithBody.header( header, value.toString() );
        }

        return this;
    }


    @Override
    public Response buildAndSend( String responseMedia ) {
        if ( responseMedia.equals( RESPONSE_JSON ) ) {
            return buildAndSend();
        }

        if ( responseMedia.equals( RESPONSE_BYTES ) ) {
            return buildAndSendForBytes();
        }

        HttpResponse< String > response = null;
        Throwable              error    = null;

        try {
            response = toSend().asString();
        } catch ( final Throwable throwable ) {
            error = throwable;
        }

        reset();

        if ( response != null ) {
            return ( new ResponseImpl() ).supplyString( response );
        }

        return ( new ResponseImpl() ).supplyError( error );
    }


    @Override
    public Response buildAndSend() {
        HttpResponse< JsonNode > response = null;
        Throwable                error    = null;

        try {
            response = toSend().asJson();
        } catch ( final Throwable throwable ) {
            error = throwable;
        }

        reset();

        if ( response != null ) {
            return ( new ResponseImpl() ).supplyJson( response );
        }

        return ( new ResponseImpl() ).supplyError( error );
    }


    protected Response buildAndSendForBytes() {
        HttpResponse< byte[] > response = null;
        Throwable              error    = null;

        try {
            response = toSend().asBytes();
        } catch ( final Throwable throwable ) {
            error = throwable;
        }

        reset();

        if ( response != null ) {
            return ( new ResponseImpl() ).supplyBytes( response );
        }

        return ( new ResponseImpl() ).supplyError( error );
    }


    @Override
    public Response buildAndStream( final Consumer< String > onLine ) {
        // Kept aside: Unirest swallows what is thrown while the body is read, and answers the status of the headers
        final AtomicReference< Exception >        cut           = new AtomicReference<>();
        final AtomicReference< RuntimeException > callerFailure = new AtomicReference<>();
        HttpResponse< String >                    response      = null;
        Throwable                                 error         = null;

        try {
            final HttpRequest< ? > request = toSend();
            final Integer          timeout = request.getRequestTimeout();
            final long             sentAt  = System.nanoTime();

            response = request.asObject( raw -> {
                cut.set( null );

                try {
                    return readStream( raw, onLine, callerFailure, timeout, sentAt );
                } catch ( final IOException | RuntimeException exception ) {
                    cut.set( exception );

                    return "";
                }
            } );
        } catch ( final Exception exception ) {
            error = exception;
        } finally {
            reset();
        }

        if ( callerFailure.get() != null ) {
            throw callerFailure.get();
        }

        if ( cut.get() != null ) {
            error = cut.get();
        }

        if ( error != null ) {
            return ( new ResponseImpl() ).supplyError( error );
        }

        return ( new ResponseImpl() ).supplyString( response );
    }


    /**
     * The timeout given to the HTTP client may stop at the headers: past it, closing the content is what frees a
     * reader waiting for a server gone silent.
     *
     * @return the body of an answer that is not a success, else an empty string
     */
    protected String readStream( final RawResponse raw, final Consumer< String > onLine, final AtomicReference< RuntimeException > callerFailure, final Integer timeout, final long sentAt ) throws IOException {
        final AtomicBoolean             timedOut = new AtomicBoolean();
        final CompletableFuture< Void > deadline = new CompletableFuture<>();

        try ( InputStream content = raw.getContent() ) {
            if ( timeout != null ) {
                final long elapsed = TimeUnit.NANOSECONDS.toMillis( System.nanoTime() - sentAt );

                deadline.thenRunAsync( () -> {
                    timedOut.set( true );
                    closeQuietly( content );
                } );
                deadline.completeOnTimeout( null, Math.max( 0, timeout - elapsed ), TimeUnit.MILLISECONDS );
            }

            String body = "";

            if ( raw.getStatus() >= 200 && raw.getStatus() < 300 ) {
                readLines( content, onLine, callerFailure );
            } else {
                body = new String( content.readAllBytes(), StandardCharsets.UTF_8 );
            }

            if ( timedOut.get() ) {
                throw new IOException( "closed" );
            }

            return body;
        } catch ( final IOException | RuntimeException exception ) {
            if ( timedOut.get() ) {
                final HttpTimeoutException timeoutException = new HttpTimeoutException( "answer not complete after " + timeout + " ms" );
                timeoutException.initCause( exception );

                throw timeoutException;
            }

            throw exception;
        } finally {
            // Also removes the timer
            deadline.cancel( false );
        }
    }


    protected void readLines( final InputStream content, final Consumer< String > onLine, final AtomicReference< RuntimeException > callerFailure ) throws IOException {
        final BufferedReader reader = new BufferedReader( new InputStreamReader( content, StandardCharsets.UTF_8 ) );

        for ( String line = reader.readLine(); line != null; line = reader.readLine() ) {
            try {
                onLine.accept( line );
            } catch ( final RuntimeException exception ) {
                callerFailure.set( exception );

                return;
            }
        }
    }


    private static void closeQuietly( final InputStream content ) {
        try {
            content.close();
        } catch ( final IOException | RuntimeException ignored ) {
            // The reader reports the timeout
        }
    }


    protected HttpRequestWithBody open( final String method, final String url ) {
        return this.instance == null ? Unirest.request( method, url ) : this.instance.request( method, url );
    }


    /**
     * The last form the request took, with the timeout of this request if one was given.
     */
    protected HttpRequest< ? > toSend() {
        HttpRequest< ? > request;

        if ( this.multipartBody != null ) {
            request = this.multipartBody;
        } else if ( this.requestBodyEntity != null ) {
            request = this.requestBodyEntity;
        } else {
            request = this.requestWithBody;
        }

        if ( this.timeout != null ) {
            request.requestTimeout( ( int ) Math.min( Integer.MAX_VALUE, this.timeout.toMillis() ) );
        }

        return request;
    }


    protected void reset() {
        this.requestWithBody   = null;
        this.requestBodyEntity = null;
        this.multipartBody     = null;
        this.timeout           = null;
    }
}
