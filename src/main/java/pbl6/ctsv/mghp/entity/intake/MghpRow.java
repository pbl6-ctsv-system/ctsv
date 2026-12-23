package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

@MappedSuperclass
public abstract class MghpRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

}
