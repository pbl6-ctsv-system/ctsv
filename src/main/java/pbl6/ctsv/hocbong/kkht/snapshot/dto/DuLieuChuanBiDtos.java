package pbl6.ctsv.hocbong.kkht.snapshot.dto;

import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos;

public final class DuLieuChuanBiDtos {
    private DuLieuChuanBiDtos(){}
    public record Lenh(long academicSnapshotId,byte[] file,String previewRevision,int[] page){
        public Lenh{file=file==null?null:file.clone();page=page.clone();}
        @Override public byte[] file(){return file==null?null:file.clone();}
        @Override public int[] page(){return page.clone();}
    }
    public record Header(String id,String roundId,String semesterId,String sourceSemesterId,String academicSnapshotId,
        int inputRevision,String scopeId,String ruleVersionId,String preparedRevision,int studentCount,int courseCount,
        int notAssessedCount,int tuitionCount,String status,String createdAt){}
    public record Receipt(Header preparedInput,String roundEtag){}
    public record Created(Receipt body,boolean replayed){}
    public record Current(String roundId,String roundEtag,Header current){}
    public record SinhVien(String studentId,String studentCode,String fullName,String programId,String nationalMajorId,
        String academicAverage,String conductScore,Boolean graduationEligible,String programType,String notAssessedReason,
        String academicStudentSnapshotId,String tuitionVersionId,String paidTuition,String tuitionSource){}
}
