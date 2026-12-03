package com.bustrack.shared;

import java.util.List;

public record Pagina<T>(List<T> items, int page, int size, long totalElements) {
    public static int desplazamiento(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || page > Integer.MAX_VALUE / size) {
            throw new ErrorApi(org.springframework.http.HttpStatus.BAD_REQUEST, "PAGINA_INVALIDA",
                    "Use page a partir de cero y size entre 1 y 100.");
        }
        return page * size;
    }
}
