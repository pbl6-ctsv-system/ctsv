package pbl6.ctsv.hocbong.kkht.xet;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real bounded executors/clock and independent maintenance, mocked DB lifecycle boundary. */
class LanXetWorkerTest {
 @Test void databasePollingFindsAcceptedWorkWithoutAnyRamSignalAndDrainStopsClaiming()throws Exception{
  var work=mock(ThucThiLanXet.class);var done=new CountDownLatch(1);var once=new AtomicInteger();var c=new ThucThiLanXet.QuyenSoHuu(1,2,1,UUID.randomUUID(),ChinhSachThuLai.macDinh());
  when(work.choNhan()).thenReturn(List.of(1L));when(work.nhan(1)).thenAnswer(a->once.getAndIncrement()==0?Optional.of(c):Optional.empty());
  doAnswer(a->{done.countDown();return null;}).when(work).tinh(c);
  var worker=new LanXetWorker(work);try{worker.start();assertThat(done.await(5,TimeUnit.SECONDS)).isTrue();assertThat(worker.sanSang()).isTrue();}finally{worker.stop();}
  assertThat(worker.isRunning()).isFalse();verify(work,times(1)).tinh(c);
 }
 @Test void uncooperativeComputeCannotBlockWatchdogAndMakesWorkerUnavailable()throws Exception{
  var work=mock(ThucThiLanXet.class);var began=new CountDownLatch(1);var release=new CountDownLatch(1);var recovered=new CountDownLatch(1);
  var c=new ThucThiLanXet.QuyenSoHuu(1,2,1,UUID.randomUUID(),new ChinhSachThuLai(1,3,2,1,2));
  when(work.choNhan()).thenReturn(List.of(1L));when(work.nhan(1)).thenReturn(Optional.of(c));when(work.nhip(c)).thenReturn(false);
  when(work.hetHan()).thenReturn(List.of(1L));doAnswer(a->{recovered.countDown();return null;}).when(work).phucHoi(1);
  doAnswer(a->{began.countDown();while(release.getCount()!=0){try{release.await(100,TimeUnit.MILLISECONDS);}catch(InterruptedException ignored){/* Deliberately hostile CPU substitute. */}}return null;}).when(work).tinh(c);
  var worker=new LanXetWorker(work);try{
   worker.start();assertThat(began.await(5,TimeUnit.SECONDS)).isTrue();assertThat(recovered.await(6,TimeUnit.SECONDS)).isTrue();
   long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);while(worker.sanSang()&&System.nanoTime()<until)Thread.sleep(50);
   assertThat(worker.sanSang()).isFalse();verify(work,times(1)).nhan(1);
  }finally{release.countDown();worker.stop();}
  assertThatThrownBy(worker::start).isInstanceOf(IllegalStateException.class).hasMessageContaining("process restart");
 }
}
