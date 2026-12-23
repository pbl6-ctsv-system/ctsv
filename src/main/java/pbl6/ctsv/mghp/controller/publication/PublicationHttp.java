package pbl6.ctsv.mghp.controller.publication;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

public final class PublicationHttp {

    private PublicationHttp() {
    }

    public static void query(HttpServletRequest req, String... allowed) {
        for (var p : req.getParameterMap().entrySet())
            if (!List.of(allowed).contains(p.getKey()) || p.getValue().length != 1)
                throw IntakeProblem.invalid("query");
        if (req.getMethod().equals("GET")
                && (req.getContentLengthLong() > 0 || req.getHeader("Transfer-Encoding") != null))
            throw IntakeProblem.invalid("body");
    }

}
