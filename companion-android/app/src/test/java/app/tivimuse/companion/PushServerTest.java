package app.tivimuse.companion;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class PushServerTest {
    private Socket connect() throws Exception {
        for (int attempt=0; attempt<100; attempt++) {
            try { Socket socket=new Socket("127.0.0.1",42992); socket.setSoTimeout(1500); return socket; }
            catch (ConnectException ignored) { Thread.sleep(10); }
        }
        throw new IOException("Server did not start");
    }
    @Test public void rejectsUnauthenticatedMetadata() throws Exception {
        PushServer server=new PushServer("private-test-key", body -> false, name -> null);
        server.start();
        try (Socket socket=connect()) {
            socket.getOutputStream().write("GET /v1/state HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            BufferedReader input=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
            assertEquals("HTTP/1.1 401 Unauthorized",input.readLine());
        } finally { server.close(); }
    }
    @Test public void eventStreamPushesSnapshotAndChangesWithoutPolling() throws Exception {
        PushServer server=new PushServer("private-test-key", body -> false, name -> null);
        server.publish("{\"protocol\":1,\"state\":\"idle\"}"); server.start();
        try (Socket socket=connect()) {
            socket.getOutputStream().write(("GET /v1/events HTTP/1.1\r\nAuthorization: Bearer private-test-key\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            BufferedReader input=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
            assertEquals("HTTP/1.1 200 OK",input.readLine());
            while(!input.readLine().isEmpty()) { }
            assertEquals("data: {\"protocol\":1,\"state\":\"idle\"}",input.readLine());
            assertEquals("",input.readLine());
            server.publish("{\"title\":\"Épisode\"}");
            assertEquals("data: {\"title\":\"Épisode\"}",input.readLine());
        } finally { server.close(); }
    }
}
