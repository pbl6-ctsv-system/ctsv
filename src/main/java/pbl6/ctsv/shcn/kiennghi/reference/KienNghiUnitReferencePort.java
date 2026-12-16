package pbl6.ctsv.shcn.kiennghi.reference;

import java.util.*;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.Unit;

public interface KienNghiUnitReferencePort {
    long source();
    List<Unit> eligible(long source);
    Map<String,String> names(long source);
}
