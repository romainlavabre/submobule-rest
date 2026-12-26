package org.romainlavabre.rest;

import com.sun.net.httpserver.HttpServer;
import kong.unirest.core.Unirest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RequestBuilderImplTest {

    private HttpServer                server;
    private AtomicReference< byte[] > received;
    private AtomicReference< String > receivedContentType;
    private AtomicReference< String > receivedCookie;
    private Integer                   globalRequestTimeout;


    @Before
    public void startTheServer() throws IOException {
        globalRequestTimeout = Unirest.config().getRequestTimeout();
        received             = new AtomicReference<>();
        receivedContentType  = new AtomicReference<>();
        receivedCookie       = new AtomicReference<>();

        server = HttpServer.create( new InetSocketAddress( "127.0.0.1", 0 ), 0 );
        server.createContext( "/json", exchange -> answer( exchange.getResponseHeaders(), exchange, 200, "{\"id\":\"abc\"}" ) );
        server.createContext( "/slow", exchange -> {
            sleep( 1500 );
            answer( exchange.getResponseHeaders(), exchange, 200, "{}" );
        } );
        server.createContext( "/echo", exchange -> {
            received.set( exchange.getRequestBody().readAllBytes() );
            receivedContentType.set( exchange.getRequestHeaders().getFirst( "Content-Type" ) );
            answer( exchange.getResponseHeaders(), exchange, 201, "{}" );
        } );
        server.createContext( "/cookies", exchange -> {
            receivedCookie.set( exchange.getRequestHeaders().getFirst( "Cookie" ) );
            exchange.getResponseHeaders().add( "Set-Cookie", "ACCESS_TOKEN=access; Path=/; HttpOnly" );
            exchange.getResponseHeaders().add( "Set-Cookie", "REFRESH_TOKEN=refresh; Path=/; HttpOnly" );
            answer( exchange.getResponseHeaders(), exchange, 200, "{}" );
        } );
        server.createContext( "/bytes", exchange -> {
            byte[] content = { 0, 1, 2, ( byte ) 255 };
            exchange.getResponseHeaders().add( "X-Subject-Token", "token" );
            exchange.sendResponseHeaders( 200, content.length );
            try ( OutputStream output = exchange.getResponseBody() ) {
                output.write( content );
            }
        } );
        server.start();
    }


    @After
    public void stopTheServer() {
        server.stop( 0 );
        Unirest.config().requestTimeout( globalRequestTimeout );
    }


    // What the applications already do must answer as in 3.1.0
    @Test
    public void a_json_request_answers_as_before() {
        Response response = Rest.builder().get( url( "/json" ) ).buildAndSend();

        assertEquals( 200, response.status() );
        assertTrue( response.isSuccess() );
        assertEquals( "abc", response.getBodyAsMap().get( "id" ) );
        assertNull( response.getError() );
        assertFalse( response.isUnreachable() );
    }


    // MyPilotClientImpl (fairfair) reads a network error as status 0
    @Test
    public void a_refused_connection_still_answers_status_0_and_now_tells_why() throws IOException {
        Response response = Rest.builder().get( "http://127.0.0.1:" + aClosedPort() + "/json" ).buildAndSend();

        assertEquals( 0, response.status() );
        assertFalse( response.isSuccess() );
        assertTrue( response.getBodyAsMap().isEmpty() );
        assertNotNull( response.getError() );
        assertTrue( response.isUnreachable() );
    }


    @Test
    public void the_timeout_of_a_request_overrides_the_global_one() {
        Unirest.config().requestTimeout( 60_000 );

        Response response = Rest.builder().get( url( "/slow" ) ).timeout( Duration.ofMillis( 300 ) ).buildAndSend();

        assertEquals( 0, response.status() );
        assertNotNull( response.getError() );
        // Sent: the server may have acted, it must not be replayed blindly
        assertFalse( response.isUnreachable() );
    }


    // service-message-broker, service-statistic and service-call-center (fairfair) set it globally
    @Test
    public void without_a_timeout_of_its_own_a_request_keeps_the_global_one() {
        Unirest.config().requestTimeout( 300 );

        Response response = Rest.builder().get( url( "/slow" ) ).buildAndSend();

        assertEquals( 0, response.status() );
        assertNotNull( response.getError() );
    }


    @Test
    public void the_timeout_of_a_request_does_not_leak_to_the_next_one() {
        Unirest.config().requestTimeout( 60_000 );
        RequestBuilder builder = Rest.builder();

        assertEquals( 0, builder.get( url( "/slow" ) ).timeout( Duration.ofMillis( 300 ) ).buildAndSend().status() );
        assertEquals( 200, builder.get( url( "/slow" ) ).buildAndSend().status() );
    }


    @Test
    public void a_raw_body_is_sent_as_is() {
        byte[] content = "a plan".getBytes( StandardCharsets.UTF_8 );

        Response response = Rest.builder().put( url( "/echo" ) ).body( content, "image/jpeg" ).buildAndSend();

        assertEquals( 201, response.status() );
        assertArrayEquals( content, received.get() );
        assertEquals( "image/jpeg", receivedContentType.get() );
    }


    @Test
    public void a_stream_body_is_sent_as_is() {
        byte[] content = "a plan, streamed".getBytes( StandardCharsets.UTF_8 );

        Response response = Rest.builder().put( url( "/echo" ) ).body( new ByteArrayInputStream( content ), "application/pdf" ).buildAndSend();

        assertEquals( 201, response.status() );
        assertArrayEquals( content, received.get() );
        assertEquals( "application/pdf", receivedContentType.get() );
    }


    @Test
    public void a_json_list_body_is_sent() {
        Rest.builder().patch( url( "/echo" ) ).jsonBody( List.of( Map.of( "op", "replace" ) ) ).buildAndSend();

        assertEquals( "[{\"op\":\"replace\"}]", new String( received.get(), StandardCharsets.UTF_8 ) );
        assertEquals( "application/json", receivedContentType.get() );
    }


    // Hydra and the captcha providers read a form
    @Test
    public void the_fields_are_sent_as_a_url_encoded_form() {
        Rest.builder().post( url( "/echo" ) ).withBasicAuth( "client", "secret" ).field( "grant_type", "client_credentials" ).field( "response", "a b&c" ).buildAndSend();

        assertTrue( receivedContentType.get(), receivedContentType.get().startsWith( RequestBuilder.FORM_URL_ENCODED ) );
        assertEquals( "grant_type=client_credentials&response=a+b%26c", new String( received.get(), StandardCharsets.UTF_8 ) );
    }


    @Test
    public void a_body_is_read_as_bytes_with_its_headers() {
        Response response = Rest.builder().get( url( "/bytes" ) ).buildAndSend( RequestBuilder.RESPONSE_BYTES );

        assertEquals( 200, response.status() );
        assertTrue( response.isSuccess() );
        assertArrayEquals( new byte[]{ 0, 1, 2, ( byte ) 255 }, response.getBodyAsBytes() );
        assertTrue( response.hasHeader( "X-Subject-Token" ) );
        assertEquals( "token", response.getHeader( "X-Subject-Token" ) );
    }


    @Test
    public void a_body_is_read_as_text() {
        Response response = Rest.builder().get( url( "/json" ) ).buildAndSend( RequestBuilder.RESPONSE_TEXT );

        assertEquals( "{\"id\":\"abc\"}", response.getBodyAsString() );
        assertEquals( 0, response.getBodyAsBytes().length );
    }


    @Test
    public void every_value_of_a_header_sent_twice_is_read() {
        Response response = Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).buildAndSend( RequestBuilder.RESPONSE_TEXT );

        assertEquals( List.of( "ACCESS_TOKEN=access; Path=/; HttpOnly", "REFRESH_TOKEN=refresh; Path=/; HttpOnly" ), response.getHeaders( "Set-Cookie" ) );
        assertEquals( List.of(), response.getHeaders( "X-Absent" ) );
    }


    @Test
    public void the_values_of_a_header_are_read_whatever_the_body() {
        assertEquals( 2, Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).buildAndSend().getHeaders( "Set-Cookie" ).size() );
        assertEquals( 2, Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).buildAndSend( RequestBuilder.RESPONSE_BYTES ).getHeaders( "set-cookie" ).size() );
    }


    @Test
    public void without_cookie_jar_a_cookie_set_is_never_sent_back() {
        Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).buildAndSend();
        Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).buildAndSend();

        assertNull( receivedCookie.get() );

        Rest.builderWithoutCookieJar().get( url( "/cookies" ) ).addHeader( "Cookie", "REFRESH_TOKEN=mine" ).buildAndSend();

        assertEquals( "REFRESH_TOKEN=mine", receivedCookie.get() );
    }


    // What the global instance did before 3.3.0, and still does
    @Test
    public void the_global_instance_keeps_its_cookie_jar() {
        Rest.builder().get( url( "/cookies" ) ).buildAndSend();
        Rest.builder().get( url( "/cookies" ) ).buildAndSend();

        assertTrue( receivedCookie.get(), receivedCookie.get().contains( "REFRESH_TOKEN=refresh" ) );
    }


    @Test
    public void a_network_error_has_no_header() throws IOException {
        Response response = Rest.builderWithoutCookieJar().get( "http://127.0.0.1:" + aClosedPort() + "/cookies" ).buildAndSend();

        assertEquals( List.of(), response.getHeaders( "Set-Cookie" ) );
    }


    @Test
    public void the_first_line_is_received_before_the_server_sent_the_last_one() {
        CountDownLatch firstLineReceived = new CountDownLatch( 1 );
        AtomicBoolean  receivedInTime    = new AtomicBoolean();
        List< String > lines             = new ArrayList<>();

        server.createContext( "/stream", exchange -> {
            exchange.sendResponseHeaders( 200, 0 );
            try ( OutputStream output = exchange.getResponseBody() ) {
                write( output, "first\n" );
                receivedInTime.set( await( firstLineReceived ) );
                write( output, "last\n" );
            }
        } );

        Response response = Rest.builder().get( url( "/stream" ) ).buildAndStream( line -> {
            lines.add( line );
            firstLineReceived.countDown();
        } );

        assertTrue( receivedInTime.get() );
        assertEquals( List.of( "first", "last" ), lines );
        assertEquals( 200, response.status() );
    }


    // What an AI provider answers: server-sent events, to a json request with a token
    @Test
    public void a_stream_keeps_its_empty_lines_its_accents_and_its_headers() {
        AtomicReference< String > authorization = new AtomicReference<>();
        List< String >            lines         = new ArrayList<>();

        server.createContext( "/events", exchange -> {
            received.set( exchange.getRequestBody().readAllBytes() );
            authorization.set( exchange.getRequestHeaders().getFirst( "Authorization" ) );
            exchange.getResponseHeaders().add( "Content-Type", "text/event-stream" );
            exchange.sendResponseHeaders( 200, 0 );
            try ( OutputStream output = exchange.getResponseBody() ) {
                write( output, "data: développé couché\n\ndata: [DONE]\n\n" );
            }
        } );

        Response response = Rest.builder().post( url( "/events" ) ).withBearerToken( "token" ).jsonBody( Map.of( "stream", true ) ).buildAndStream( lines::add );

        assertEquals( List.of( "data: développé couché", "", "data: [DONE]", "" ), lines );
        assertEquals( "{\"stream\":true}", new String( received.get(), StandardCharsets.UTF_8 ) );
        assertEquals( "Bearer token", authorization.get() );
        assertTrue( response.isSuccess() );
        assertEquals( "text/event-stream", response.getHeader( "Content-Type" ) );
        assertEquals( "", response.getBodyAsString() );
        assertNull( response.getError() );
    }


    @Test
    public void an_answer_in_error_is_not_streamed_and_keeps_its_body() {
        List< String > lines = new ArrayList<>();
        server.createContext( "/refused", exchange -> answer( exchange.getResponseHeaders(), exchange, 429, "{\"message\":\"dépassé\"}" ) );

        Response response = Rest.builder().get( url( "/refused" ) ).buildAndStream( lines::add );

        assertEquals( 429, response.status() );
        assertFalse( response.isSuccess() );
        assertEquals( "{\"message\":\"dépassé\"}", response.getBodyAsString() );
        assertNull( response.getError() );
        assertTrue( lines.isEmpty() );
    }


    @Test
    public void a_stream_from_an_unreachable_server_answers_status_0() throws IOException {
        List< String > lines = new ArrayList<>();

        Response response = Rest.builder().get( "http://127.0.0.1:" + aClosedPort() + "/stream" ).buildAndStream( lines::add );

        assertEquals( 0, response.status() );
        assertTrue( response.isUnreachable() );
        assertTrue( lines.isEmpty() );
    }


    @Test
    public void a_stream_cut_in_the_middle_is_not_a_success() {
        List< String > lines = new ArrayList<>();

        server.createContext( "/cut", exchange -> {
            exchange.sendResponseHeaders( 200, 1000 );
            write( exchange.getResponseBody(), "first\nsec" );
            exchange.close();
        } );

        Response response = Rest.builder().get( url( "/cut" ) ).buildAndStream( lines::add );

        assertEquals( List.of( "first" ), lines );
        assertEquals( 0, response.status() );
        assertFalse( response.isSuccess() );
        assertNotNull( response.getError() );
        // Sent: it must not be replayed blindly
        assertFalse( response.isUnreachable() );
    }


    // Once the headers are there, the HTTP client no longer watches the time
    @Test( timeout = 10_000 )
    public void a_stream_gone_silent_is_stopped_by_the_timeout() {
        CountDownLatch testDone = new CountDownLatch( 1 );
        List< String > lines    = new ArrayList<>();

        server.createContext( "/silent", exchange -> {
            exchange.sendResponseHeaders( 200, 0 );
            write( exchange.getResponseBody(), "first\n" );
            await( testDone );
            exchange.close();
        } );

        try {
            Response response = Rest.builder().get( url( "/silent" ) ).timeout( Duration.ofMillis( 500 ) ).buildAndStream( lines::add );

            assertEquals( List.of( "first" ), lines );
            assertEquals( 0, response.status() );
            assertTrue( String.valueOf( response.getError() ), response.getError() instanceof HttpTimeoutException );
            assertFalse( response.isUnreachable() );
        } finally {
            testDone.countDown();
        }
    }


    @Test
    public void an_exception_of_the_caller_stops_the_stream_and_reaches_it() {
        IllegalStateException failure = new IllegalStateException( "unreadable" );
        List< String >        lines   = new ArrayList<>();
        RequestBuilder        builder = Rest.builder();

        server.createContext( "/lines", exchange -> {
            exchange.sendResponseHeaders( 200, 0 );
            try ( OutputStream output = exchange.getResponseBody() ) {
                write( output, "first\nsecond\n" );
            }
        } );

        IllegalStateException thrown = assertThrows( IllegalStateException.class, () -> builder.get( url( "/lines" ) ).buildAndStream( line -> {
            lines.add( line );
            throw failure;
        } ) );

        assertSame( failure, thrown );
        assertEquals( List.of( "first" ), lines );
        assertEquals( 200, builder.get( url( "/json" ) ).buildAndSend().status() );
    }


    private static void write( OutputStream output, String content ) throws IOException {
        output.write( content.getBytes( StandardCharsets.UTF_8 ) );
        output.flush();
    }


    private static boolean await( CountDownLatch latch ) {
        try {
            return latch.await( 5, TimeUnit.SECONDS );
        } catch ( InterruptedException e ) {
            Thread.currentThread().interrupt();

            return false;
        }
    }


    private String url( String path ) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }


    private static int aClosedPort() throws IOException {
        try ( ServerSocket socket = new ServerSocket( 0 ) ) {
            return socket.getLocalPort();
        }
    }


    private static void answer( com.sun.net.httpserver.Headers headers, com.sun.net.httpserver.HttpExchange exchange, int status, String body ) throws IOException {
        byte[] content = body.getBytes( StandardCharsets.UTF_8 );
        headers.add( "Content-Type", "application/json" );
        exchange.sendResponseHeaders( status, content.length );

        try ( OutputStream output = exchange.getResponseBody() ) {
            output.write( content );
        }
    }


    private static void sleep( long millis ) {
        try {
            Thread.sleep( millis );
        } catch ( InterruptedException e ) {
            Thread.currentThread().interrupt();
        }
    }
}
