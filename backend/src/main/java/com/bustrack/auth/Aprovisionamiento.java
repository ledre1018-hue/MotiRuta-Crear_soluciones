package com.bustrack.auth;

import com.bustrack.BusTrackApplication;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class Aprovisionamiento {
    private static final Set<String> OPCIONES = Set.of("accion", "nit", "empresa", "usuario", "rol", "password-stdin");

    private Aprovisionamiento() {}

    public static int ejecutar(String[] argumentos) {
        char[] contrasena = null;
        try {
            var opciones = new DefaultApplicationArguments(argumentos);
            var solicitud = validar(opciones);
            CharBuffer secreto = null;
            if (solicitud.accion() != Accion.DESACTIVAR) {
                contrasena = leerContrasena(opciones.containsOption("password-stdin"));
                secreto = CharBuffer.wrap(contrasena);
                validarContrasena(secreto);
            }

            var app = new SpringApplication(BusTrackApplication.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setApplicationContextFactory(tipo -> new AnnotationConfigApplicationContext());
            app.addInitializers(contexto -> {
                if (contexto.getEnvironment().matchesProfiles("demo")) {
                    throw new IllegalArgumentException("Desactiva el perfil demo antes de aprovisionar una cuenta.");
                }
            });
            try (var contexto = app.run()) {
                var cuentas = contexto.getBean(AltaCuentas.class);
                String hash = secreto == null ? null : contexto.getBean(PasswordEncoder.class).encode(secreto);
                var datos = solicitud.datos();
                switch (solicitud.accion()) {
                    case CREAR -> {
                        long id = cuentas.crear(datos, hash);
                        System.out.printf("Cuenta %s creada (ID %d, rol %s).%n", datos.usuario(), id, datos.rol());
                    }
                    case DESACTIVAR -> {
                        cuentas.desactivar(datos.nit(), datos.usuario());
                        System.out.printf("Cuenta %s desactivada.%n", datos.usuario());
                    }
                    case RESTABLECER -> {
                        cuentas.restablecer(datos.nit(), datos.usuario(), hash);
                        System.out.printf("Contraseña restablecida para %s.%n", datos.usuario());
                    }
                }
            }
            return 0;
        } catch (IllegalArgumentException | IOException error) {
            System.err.println(error.getMessage());
            return 1;
        } finally {
            if (contrasena != null) Arrays.fill(contrasena, '\0');
        }
    }

    private static Solicitud validar(DefaultApplicationArguments opciones) {
        if (!opciones.getNonOptionArgs().isEmpty() || !OPCIONES.containsAll(opciones.getOptionNames())
                || (opciones.containsOption("password-stdin") && !opciones.getOptionValues("password-stdin").isEmpty())) {
            throw new IllegalArgumentException("Usa --nit y --usuario. Indica --accion=crear, desactivar o restablecer si corresponde.");
        }
        String nit = valor(opciones, "nit", 30, true);
        String usuario = Usuarios.normalizar(valor(opciones, "usuario", 80, true));
        if (usuario.length() > 80) throw new IllegalArgumentException("El nombre de usuario supera 80 caracteres.");
        String accionTexto = opciones.containsOption("accion") ? valor(opciones, "accion", 20, true) : "crear";
        Accion accion = switch (accionTexto) {
            case "crear" -> Accion.CREAR;
            case "desactivar" -> Accion.DESACTIVAR;
            case "restablecer" -> Accion.RESTABLECER;
            default -> throw new IllegalArgumentException("Indica crear, desactivar o restablecer en --accion.");
        };
        if (accion != Accion.CREAR) {
            if (opciones.containsOption("empresa") || opciones.containsOption("rol")
                    || (accion == Accion.DESACTIVAR && opciones.containsOption("password-stdin"))) {
                throw new IllegalArgumentException("La acción solo admite --nit y --usuario. Restablecer admite también --password-stdin.");
            }
            return new Solicitud(accion, new AltaCuentas.Datos(nit, null, usuario, null));
        }
        String empresa = valor(opciones, "empresa", 150, false);
        String rolTexto = valor(opciones, "rol", 30, true);
        AltaCuentas.Rol rol;
        try {
            rol = AltaCuentas.Rol.valueOf(rolTexto);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Indica ADMIN_EMPRESA o PLANILLERO en --rol.");
        }
        if (empresa != null && rol != AltaCuentas.Rol.ADMIN_EMPRESA) {
            throw new IllegalArgumentException("La primera cuenta de una empresa nueva debe ser ADMIN_EMPRESA.");
        }
        return new Solicitud(accion, new AltaCuentas.Datos(nit, empresa, usuario, rol));
    }

    private static void validarContrasena(CharBuffer secreto) {
        var codificada = StandardCharsets.UTF_8.encode(secreto.asReadOnlyBuffer());
        try {
            if (secreto.codePoints().count() < 12 || secreto.codePoints().allMatch(Character::isWhitespace)
                    || codificada.remaining() > 72) {
                throw new IllegalArgumentException("La contraseña debe tener al menos 12 caracteres y hasta 72 bytes.");
            }
        } finally {
            Arrays.fill(codificada.array(), (byte) 0);
        }
    }

    private static String valor(DefaultApplicationArguments opciones, String nombre, int maximo, boolean obligatorio) {
        var valores = opciones.getOptionValues(nombre);
        if (valores == null && !obligatorio) return null;
        if (valores == null || valores.size() != 1 || valores.getFirst().isBlank()
                || valores.getFirst().strip().length() > maximo || valores.getFirst().codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Indica una vez --" + nombre + " con un valor de hasta " + maximo + " caracteres.");
        }
        return valores.getFirst().strip();
    }

    private static char[] leerContrasena(boolean desdeEntrada) throws IOException {
        if (desdeEntrada) {
            var linea = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
            if (linea == null) throw new IllegalArgumentException("Falta la contraseña en la entrada estándar.");
            return linea.toCharArray();
        }
        var consola = System.console();
        if (consola == null) throw new IllegalArgumentException("Abre una terminal interactiva o usa --password-stdin con una entrada protegida.");
        char[] primera = consola.readPassword("Contraseña de la cuenta: ");
        char[] segunda = consola.readPassword("Confirma la contraseña: ");
        try {
            if (primera == null || segunda == null || !Arrays.equals(primera, segunda)) {
                if (primera != null) Arrays.fill(primera, '\0');
                throw new IllegalArgumentException("Las contraseñas no coinciden.");
            }
            return primera;
        } finally {
            if (segunda != null) Arrays.fill(segunda, '\0');
        }
    }

    private enum Accion { CREAR, DESACTIVAR, RESTABLECER }
    private record Solicitud(Accion accion, AltaCuentas.Datos datos) {}
}
