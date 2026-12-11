package com.bustrack.shared;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

public final class ErrorApi extends ErrorResponseException {
    public ErrorApi(HttpStatus status, String codigo, String detalle) {
        super(status, problema(status, codigo, detalle), null);
    }

    public static ProblemDetail problema(HttpStatus status, String codigo, String detalle) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(status, detalle);
        problema.setProperty("code", codigo);
        return problema;
    }
}
