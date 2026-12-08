package pbl6.ctsv.hocbong.kkht.xet.service;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** One bounded compute slot; DB polling is authoritative. Watchdog/heartbeat never share the compute executor. */
public final class LanXetWorker implements SmartLifecycle {
 private static final org.slf4j.Logger LOG=LoggerFactory.getLogger(LanXetWorker.class);
 private final ThucThiLanXet work;private final AtomicBoolean running=new AtomicBoolean(),busy=new AtomicBoolean(),healthy=new AtomicBoolean(true);
 private final AtomicReference<ThucThiLanXet.QuyenSoHuu> current=new AtomicReference<>();
 private volatile long nextHeartbeat,lostAt,nextMetrics;private volatile Thread computeThread;
 private ScheduledExecutorService timers;private ExecutorService compute;
 public LanXetWorker(ThucThiLanXet work){this.work=work;}
 public boolean sanSang(){return running.get()&&healthy.get();}
 @Override public synchronized void start(){
  if(!healthy.get())throw new IllegalStateException("Unhealthy HB worker requires process restart");
  if(!running.compareAndSet(false,true))return;
  // One handoff slot covers the gap between busy=false and the old Runnable returning.
  compute=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(1),factory("hb-run-compute"),new ThreadPoolExecutor.AbortPolicy());
  timers=Executors.newScheduledThreadPool(2,factory("hb-run-maintenance"));
  timers.scheduleWithFixedDelay(()->safe(this::scan),0,5,TimeUnit.SECONDS);
  timers.scheduleWithFixedDelay(()->safe(this::watchdog),0,5,TimeUnit.SECONDS);
  timers.scheduleWithFixedDelay(()->safe(this::heartbeat),1,1,TimeUnit.SECONDS);
 }
 private static ThreadFactory factory(String name){return r->{var t=new Thread(r,name);t.setDaemon(true);return t;};}
 private void scan(){
  if(!sanSang()||!busy.compareAndSet(false,true))return;
  try{compute.execute(()->{
   computeThread=Thread.currentThread();
   try{for(long id:work.choNhan()){
    if(!running.get()||!healthy.get())break;var claim=work.nhan(id);if(claim.isEmpty())continue;
    var c=claim.get();nextHeartbeat=System.nanoTime()+TimeUnit.SECONDS.toNanos(c.policy().heartbeatSeconds());lostAt=0;current.set(c);
    try{work.tinh(c);}catch(RuntimeException e){work.thatBai(c,e);}break;
   }}catch(OutOfMemoryError e){healthy.set(false);throw e;}
   catch(RuntimeException e){LOG.warn("HB run lifecycle interrupted; code=DEPENDENCY_UNAVAILABLE");}
   finally{current.set(null);computeThread=null;busy.set(false);Thread.interrupted();}
  });}catch(RejectedExecutionException e){busy.set(false);healthy.set(false);}
 }
 private void watchdog(){
  for(long id:work.hetHan())work.phucHoi(id);
  if(System.nanoTime()>=nextMetrics){var m=work.thongKe();if(m!=null&&m.active()>0)LOG.info("HB run queue: active={}, queueAgeSeconds={}, healthy={}",m.active(),m.queueAgeSeconds(),healthy.get());nextMetrics=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);}
  if(current.get()!=null&&lostAt!=0&&System.nanoTime()-lostAt>TimeUnit.SECONDS.toNanos(5)){
   healthy.set(false);LOG.error("HB run compute did not stop after fencing; worker unavailable until restart");
  }
 }
 private void heartbeat(){
  var c=current.get();if(c==null||lostAt!=0||System.nanoTime()<nextHeartbeat)return;
  if(!work.nhip(c)){lostAt=System.nanoTime();var t=computeThread;if(t!=null)t.interrupt();}
  else nextHeartbeat=System.nanoTime()+TimeUnit.SECONDS.toNanos(c.policy().heartbeatSeconds());
 }
 private void safe(Runnable r){try{r.run();}catch(RuntimeException e){LOG.warn("HB run maintenance unavailable; code=DEPENDENCY_UNAVAILABLE");}}
 @Override public synchronized void stop(){
  if(!running.compareAndSet(true,false))return;
  compute.shutdown();boolean drained=false;try{drained=compute.awaitTermination(30,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
  timers.shutdownNow();if(!drained){healthy.set(false);compute.shutdownNow();}
 }
 @Override public boolean isRunning(){return running.get();}
 @Override public int getPhase(){return Integer.MAX_VALUE-100;}
}
