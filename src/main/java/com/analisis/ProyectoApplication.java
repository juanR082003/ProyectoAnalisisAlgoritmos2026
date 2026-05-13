package com.analisis;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

/**
 * Punto de entrada principal de la aplicación.
 *
 * Al ejecutarse, Spring Boot:
 *   1. Levanta el servidor web Tomcat embebido en el puerto 9090.
 *   2. Registra todos los beans anotados con @Component, @Service, @RestController.
 *   3. Ejecuta DataInitializer (que carga ETL + Similitud + Análisis).
 *   4. El dashboard queda disponible en http://localhost:9090
 *
 * Se excluye Spring Security para evitar el formulario de login automático
 * que Spring activa cuando detecta la dependencia en el classpath.
 */
@SpringBootApplication(exclude = {
    SecurityAutoConfiguration.class,
    UserDetailsServiceAutoConfiguration.class
})
public class ProyectoApplication {

    public static void main(String[] args) {
        // Inicia el contexto de Spring Boot y el servidor web
        SpringApplication.run(ProyectoApplication.class, args);
    }
}
