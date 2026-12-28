import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.UUID;

/** Local fixtures only. No network. */
public final class SyncProbeTest {
    public static void main(String[] args) {
        var root = JsonNodeFactory.instance.objectNode();
        var epoch = UUID.randomUUID().toString();
        var resources = root.putArray("resources");
        root.putArray("activeGroups");
        root.putObject("source").put("active", true).put("configured", true).put("sourceCode", "SIMULATED");
        root.putObject("readiness").put("readyCount", 27).put("dirtyCount", 0).put("missingCount", 0)
                .put("runningCount", 0).put("errorCount", 0).put("epochConsistent", true).put("sourceEpoch", epoch);
        for (var resource : SyncProbe.DAG) {
            int order = resources.size() + 1;
            resources.addObject().put("resource", resource).put("dagOrder", order)
                    .put("readEligible", true).put("dirty", false).putObject("checkpoint")
                    .put("sourceEpoch", epoch).put("ctVersion", 12);
        }
        SyncProbe.verify(root, "SIMULATED", epoch, true, true);
        reject(() -> SyncProbe.verify(root, "OTHER", epoch, true, true));
        reject(() -> SyncProbe.verify(root, "SIMULATED", epoch, false, true));
        reject(() -> SyncProbe.verify(root, "SIMULATED", UUID.randomUUID().toString(), true, true));
        var item=(com.fasterxml.jackson.databind.node.ObjectNode)resources.get(0);
        item.put("dirty",true);
        reject(() -> SyncProbe.verify(root,"SIMULATED", epoch,true,true));
        item.put("dirty",false).put("resource","students");
        reject(() -> SyncProbe.verify(root,"SIMULATED", epoch,true,true));
        item.put("resource","units").putNull("checkpoint");
        reject(() -> SyncProbe.verify(root,"SIMULATED", epoch,true,true));
        resources.remove(0);
        reject(() -> SyncProbe.verify(root,"SIMULATED", epoch,true,true));
        var detail = JsonNodeFactory.instance.objectNode();
        detail.put("status","INTERRUPTED").put("reason","D4 demo interrupt");
        detail.putArray("items").addObject().put("status","INTERRUPTED");
        SyncProbe.interrupted(detail);
        detail.withArray("items").addObject().put("status","RUNNING");
        reject(() -> SyncProbe.interrupted(detail));
        detail.put("status","SUCCESS");
        reject(() -> SyncProbe.interrupted(detail));
        SyncProbe.expired(409, root.put("code", "FULL_SYNC_REQUIRED"));
        reject(() -> SyncProbe.expired(409, root.put("code", "SOURCE_LINEAGE_INVALID")));
        reject(() -> SyncProbe.expired(200, root.put("mode","incremental")));
        var page = JsonNodeFactory.instance.objectNode().put("totalElements",3);
        var terms = page.putArray("items");
        for (String code : java.util.List.of("2510", "2520", "2610")) terms.addObject().put("code", code);
        SyncProbe.verifyS3Terms(page);
        reject(() -> SyncProbe.verifyS3Terms(page.put("totalElements",4)));
        page.put("totalElements",3);
        terms.remove(2);
        terms.addObject().put("code","2510");
        reject(() -> SyncProbe.verifyS3Terms(page));
        System.out.println("S3 offline semester fixtures 1 valid + 2 rejected");
        System.out.println("D4 offline 3 valid + 11 rejected");
    }

    private static void reject(Runnable test) {
        try { test.run(); }
        catch (AssertionError expected) { return; }
        throw new AssertionError("invalid fixture accepted");
    }
}
