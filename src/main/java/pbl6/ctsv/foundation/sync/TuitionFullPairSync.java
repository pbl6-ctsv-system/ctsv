package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Both full exports are reduced outside SQL transactions; one fenced commit publishes the pair. */
final class TuitionFullPairSync {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final DurableSyncStore store;
    private final URI base;
    private final String key;
    private final long source;

    TuitionFullPairSync(DurableSyncStore store, URI base, String key, long source) {
        this.store=store; this.base=base; this.key=key; this.source=source;
    }

    record Export(JsonNode header, long count) {}

    DurableSyncStore.Outcome sync(UUID group, Consumer<UUID> started) {
        try(var paid=group==null?store.acquire(source,SyncResourceRegistry.TUITION_PAID)
                :store.acquireInGroup(source,SyncResourceRegistry.TUITION_PAID,group)) {
            var due=store.acquireTuitionCompanion(paid);
            try(var paidClient=new CtHttpClient(base,paid.resource,key,SyncResourceRegistry.entry(paid.resource).defaultLimit());
                var dueClient=new CtHttpClient(base,due.resource,key,SyncResourceRegistry.entry(due.resource).defaultLimit())) {
                for(int attempt=0;attempt<3;attempt++) {
                    var totals=new TuitionAggregation();
                    var active=new ArrayList<Export>();
                    UUID[] runs=new UUID[2];
                    try {
                        var p=download(paidClient,paid.resource,totals,true,()->guard(paid,due),first->{
                            runs[0]=begin(paid,first,group);
                            if(started!=null) started.accept(runs[0]);
                        },active);
                        var d=download(dueClient,due.resource,totals,false,()->guard(paid,due),first->{
                            runs[1]=begin(due,first,group);
                        },active);
                        if(!p.header().path("source_epoch").equals(d.header().path("source_epoch"))
                                || !p.header().path("to_version").equals(d.header().path("to_version")))
                            throw new IllegalStateException("SYNC_NOT_READY");
                        String report=report(totals,p,d,runs);
                        return store.finishTuitionPair(paid,due,runs[0],runs[1],p.header(),d.header(),p.count(),d.count(),report,
                                c->TuitionFullPairTarget.apply(c,source,totals,runs[0],runs[1]));
                    } catch(Exception e) {
                        var error=SyncErrors.classify(e);
                        if(runs[0]!=null) store.fail(paid,runs[0],group,error.code(),error.detail());
                        else store.recordPreRunFailure(paid,group,error,"full",attempt+1,false);
                        if(runs[1]!=null) store.fail(due,runs[1],group,error.code(),error.detail());
                        // Every retry discards BOTH reductions, never mixes a previous export with a fresh side.
                        if(attempt<2 && ("SYNC_NOT_READY".equals(e.getMessage())
                                || e instanceof CtHttpClient.RemoteFailure remote && "EXPORT_EXPIRED".equals(remote.code))) continue;
                        if(e instanceof RuntimeException runtime) throw runtime;
                        throw new IllegalStateException("Tuition full-pair sync failed; previous totals preserved",e);
                    } finally {
                        for(int i=0;i<active.size();i++) {
                            var h=active.get(i).header();
                            (i==0?paidClient:dueClient).completeBestEffort(UUID.fromString(h.path("export_id").asText()),
                                    UUID.fromString(h.path("source_epoch").asText()));
                        }
                    }
                }
                throw new IllegalStateException("Bounded tuition snapshot recovery exhausted");
            }
        } catch(java.sql.SQLException e) { throw new IllegalStateException("Target database unavailable",e); }
    }

    private UUID begin(DurableSyncStore.Lease lease,JsonNode first,UUID group) {
        try {
            var state=store.state(lease);
            if(state.incompleteEpoch()!=null) throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED");
            if(state.checkpoint()==null) {
                try(var s=lease.connection.prepareStatement("SELECT TOP(1) id FROM dbo.hoc_phi_sinh_vien_ky WHERE he_thong_nguon_id=?")) {
                    s.setLong(1,source);
                    try(var r=s.executeQuery()) {
                        if(r.next()) throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED");
                    }
                }
            }
            UUID run=store.beginRun(lease,first,group);
            return run;
        } catch(RuntimeException e) { throw e; }
        catch(Exception e) { throw new IllegalStateException("Tuition run could not start",e); }
    }

    private static void guard(DurableSyncStore.Lease paid,DurableSyncStore.Lease due) {
        try { paid.beforeHttp(); due.beforeHttp(); }
        catch(java.sql.SQLException e) { throw new IllegalStateException("Target database unavailable",e); }
    }

    static Export download(CtHttpClient client,String resource,TuitionAggregation totals,boolean paid,
                           Runnable guard,Consumer<JsonNode> onFirst,List<Export> active) {
        var entry=SyncResourceRegistry.entry(resource);
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(entry.deadlineSeconds());
        JsonNode page=client.firstPage(null,null,guard); // Explicit FULL even when a checkpoint exists.
        var header=DurableSyncStore.anchor(page);
        active.add(new Export(header,0));
        onFirst.accept(page);
        long count=0,bytes=0,last=0;
        var cursors=new java.util.HashSet<String>();
        while(true) {
            if(Thread.currentThread().isInterrupted()) throw new IllegalStateException("INTERRUPTED");
            if(System.nanoTime()>deadline) throw new IllegalStateException("Tuition export deadline exceeded");
            CtSchema.forResource(resource).validate(page);
            if(!"full".equals(page.path("mode").asText()) || !header.equals(DurableSyncStore.anchor(page)))
                throw new IllegalArgumentException("Tuition export metadata changed");
            int size=page.path("items").size();
            count+=size; bytes+=page.toString().getBytes(StandardCharsets.UTF_8).length;
            if(size>entry.defaultLimit() || count>entry.maxRows() || bytes>entry.maxBytes()
                    || size==0 && !page.path("next_cursor").isNull())
                throw new IllegalArgumentException("Tuition export bounds exceeded");
            for(var item:page.path("items")) {
                long id=CtSchema.number(item.path("source_id"));
                if(id<=last) throw new IllegalArgumentException("Tuition source order changed across pages");
                last=id; totals.add(item.path("data"),paid);
            }
            if(page.path("next_cursor").isNull()) return new Export(header,count);
            String cursor=page.path("next_cursor").textValue();
            if(!cursors.add(cursor)) throw new IllegalArgumentException("Tuition cursor repeated");
            page=client.next(cursor,guard);
        }
    }

    private static String report(TuitionAggregation totals,Export p,Export d,UUID[] runs) {
        var report=JSON.createObjectNode().put("mappingVersion",TuitionAggregation.MAPPING_VERSION)
                .put("paidRunId",runs[0].toString()).put("dueRunId",runs[1].toString())
                .put("paidRows",p.count()).put("dueRows",d.count()).put("totalGroups",totals.rows().size())
                .put("missingSidePolicy","ZERO").put("nullAmountPolicy","ZERO").put("negativeDuePolicy","KEEP_SIGNED");
        long paidOnly=0,dueOnly=0,negativeDue=0;
        var details=report.putArray("negativeDueGroups");
        for(var row:totals.rows()) {
            if(row.paidLines()==0) dueOnly++;
            if(row.dueLines()==0) paidOnly++;
            if(row.due()!=null && row.due().signum()<0) {
                negativeDue++;
                if(details.size()<100) details.addObject().put("studentSourceId",row.studentSourceId())
                        .put("semesterCode",row.semesterCode()).put("due",row.due().toPlainString());
            }
        }
        report.put("paidOnlyGroups",paidOnly).put("dueOnlyGroups",dueOnly).put("negativeDueGroupCount",negativeDue)
                .put("publishedGroups",totals.rows().size()).put("negativeDueDetailsTruncated",negativeDue>100);
        return report.toString();
    }
}
