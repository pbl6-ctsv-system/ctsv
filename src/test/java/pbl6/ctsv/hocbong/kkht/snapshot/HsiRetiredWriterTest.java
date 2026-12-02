package pbl6.ctsv.hocbong.kkht.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class HsiRetiredWriterTest {
    @Test void directTuitionVersionWriterIsRetiredEvenWithoutAController(){
        var repo=mock(pbl6.ctsv.hocbong.kkht.hocphi.repository.HocPhiPhienRepository.class);
        var fees=new pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPhienService(repo,Clock.systemUTC());
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThatThrownBy(()->fees.luu(null,null,7,new HocBongAccess.Actor(1,null,2L)))
            .isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(410);assertThat(e.code()).isEqualTo("INPUT_PREPARATION_RETIRED");});verifyNoInteractions(repo);
        }finally{TransactionSynchronizationManager.setActualTransactionActive(false);}
    }
    @Test void freshAcademicCommandIsRetiredBeforeSourceAndWrites(){
        var repo=mock(SnapshotHocVuRepository.class);var source=mock(HocVuService.class);var audit=mock(NhatKyHocBongWriter.class);
        var service=new SnapshotHocVuService(repo,mock(DotXetRepository.class),mock(QuyTacApDungAccess.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThatThrownBy(()->service.chup(7,"\"original\"",UUID.randomUUID(),new HocBongAccess.Actor(1,null,2L)))
            .isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(410);assertThat(e.code()).isEqualTo("INPUT_PREPARATION_RETIRED");});
            verifyNoInteractions(source,audit);verify(repo,never()).persist(any());
        }finally{TransactionSynchronizationManager.setActualTransactionActive(false);}
    }
}
