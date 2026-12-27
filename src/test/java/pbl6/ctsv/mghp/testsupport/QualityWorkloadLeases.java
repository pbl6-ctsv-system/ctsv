package pbl6.ctsv.mghp.testsupport;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Test-only account allocation. No business endpoints, data access, tokens or authentication bypass. */
public final class QualityWorkloadLeases implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService executor=Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String,Map<String,Integer>> assignments=new LinkedHashMap<>();

    public QualityWorkloadLeases(String secret,int studentLimit) throws IOException {
        assignments.put("students",new LinkedHashMap<>());
        assignments.put("drain",new LinkedHashMap<>());
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),16);
        server.setExecutor(executor);
        server.createContext("/claim",exchange->{
            try {
                String supplied=exchange.getRequestHeaders().getFirst("X-Quality-Key");
                if(!"GET".equals(exchange.getRequestMethod()) || supplied==null || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))) {
                    exchange.sendResponseHeaders(403,-1);return;
                }
                String query=exchange.getRequestURI().getRawQuery();
                if(query==null || !query.matches("role=(students|drain)&vu=[1-9][0-9]*")) {exchange.sendResponseHeaders(400,-1);return;}
                String[] values=query.split("&");
                String role=values[0].substring(5),vu=values[1].substring(3);
                int slot;
                synchronized(assignments) {
                    var group=assignments.get(role);
                    if(!group.containsKey(vu) && group.size()>=(role.equals("students")?studentLimit:4)) {exchange.sendResponseHeaders(409,-1);return;}
                    slot=group.computeIfAbsent(vu,ignored->group.size());
                }
                byte[] body=("{\"slot\":"+slot+"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            }
            finally {exchange.close();}
        });
        server.start();
    }

    public String url() {return "http://127.0.0.1:"+server.getAddress().getPort();}
    public Map<String,Map<String,Integer>> snapshot() {
        synchronized(assignments) {
            var copy=new LinkedHashMap<String,Map<String,Integer>>();
            assignments.forEach((role,values)->copy.put(role,Map.copyOf(values)));
            return copy;
        }
    }
    public void close() {server.stop(0);executor.shutdownNow();}
}
