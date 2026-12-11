package com.bustrack;

import com.bustrack.auth.Aprovisionamiento;
import java.time.Clock;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class BusTrackApplication {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("aprovisionar")) {
            System.exit(Aprovisionamiento.ejecutar(Arrays.copyOfRange(args, 1, args.length)));
            return;
        }
        SpringApplication.run(BusTrackApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
