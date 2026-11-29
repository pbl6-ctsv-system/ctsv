package pbl6.ctsv.mghp.reports;
final class ReportsProblem extends RuntimeException {
 final int status;final String field;
 ReportsProblem(int status,String code,String field){super(code);this.status=status;this.field=field;}
 static ReportsProblem invalid(String field){return new ReportsProblem(400,"VALIDATION_ERROR",field);}
 static ReportsProblem missing(){return new ReportsProblem(404,"NOT_FOUND","roundId");}
}
