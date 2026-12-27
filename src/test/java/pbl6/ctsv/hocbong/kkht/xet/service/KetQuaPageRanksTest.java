package pbl6.ctsv.hocbong.kkht.xet.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static org.junit.jupiter.api.Assertions.*;

class KetQuaPageRanksTest {
    private static final long LARGE=9007199254740993L;
    private final XepHangKetQua.Nhom group=new XepHangKetQua.Nhom(null,List.of(1L,LARGE,3L),List.of(1L,LARGE),3,2,1,0,"0","0");

    @Test void ranksWithinEachGroupAndOnlyKeepsEligibleRowsOnPage(){
        var other=new XepHangKetQua.Nhom(null,List.of(4L),List.of(4L),1,1,0,0,"0","0");
        var manifest=new XepHangKetQua.Manifest(1,"test",List.of(group,other));
        assertEquals(Map.of(LARGE,2,4L,1),KetQuaService.pageRanks(manifest,List.of(4L,3L,LARGE)));
        assertTrue(KetQuaService.pageRanks(manifest,List.of()).isEmpty());
    }

    @Test void failsOnDuplicateRequestedOrRankedId(){
        var manifest=new XepHangKetQua.Manifest(1,"test",List.of(group,group));
        assertThrows(HocBongFailure.class,()->KetQuaService.pageRanks(manifest,List.of(LARGE)));
        assertThrows(HocBongFailure.class,()->KetQuaService.pageRanks(manifest,List.of(3L,3L)));
    }
}
