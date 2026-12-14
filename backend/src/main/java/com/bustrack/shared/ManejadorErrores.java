package com.bustrack.shared;

import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Unifica los errores de binding/validación de Spring con el mismo formato
 * (código estable y detalle en español) que los errores de negocio de ErrorApi.
 * El orden máximo es necesario porque spring.mvc.problemdetails habilita el
 * ProblemDetailsExceptionHandler de Boot, que si no captura estos errores antes.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ManejadorErrores {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail datosInvalidos(MethodArgumentNotValidException error) {
        String detalle = error.getBindingResult().getFieldErrors().stream()
                .map(campo -> campo.getField() + ": " + campo.getDefaultMessage())
                .collect(Collectors.joining("; "));
        if (detalle.isBlank()) {
            detalle = "Los datos enviados no son válidos.";
        } else {
            detalle = "Revisa los datos: " + detalle + ".";
        }
        return ErrorApi.problema(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", detalle);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail restricciones(ConstraintViolationException error) {
        String detalle = error.getConstraintViolations().stream()
                .map(violacion -> violacion.getPropertyPath() + ": " + violacion.getMessage())
                .collect(Collectors.joining("; "));
        return ErrorApi.problema(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS",
                detalle.isBlank() ? "Los datos enviados no son válidos." : "Revisa los datos: " + detalle + ".");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail jsonInvalido(HttpMessageNotReadableException error) {
        return ErrorApi.problema(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS",
                "El contenido no es JSON válido. Revisa el formato enviado.");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ProblemDetail encabezadoFaltante(MissingRequestHeaderException error) {
        return ErrorApi.problema(HttpStatus.BAD_REQUEST, "ENCABEZADO_REQUERIDO",
                "Falta el encabezado requerido: " + error.getHeaderName() + ".");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail parametroInvalido(MethodArgumentTypeMismatchException error) {
        return ErrorApi.problema(HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO",
                "El parámetro " + error.getName() + " no tiene un formato válido.");
    }
}
