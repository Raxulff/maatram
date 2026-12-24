package org.maatram.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** When the website is bundled into the server (docker compose), its sign-in pages open the React app. */
@Configuration
public class WebPages implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry r) {
        r.addViewController("/login").setViewName("forward:/index.html");
        r.addViewController("/admin").setViewName("forward:/index.html");
        r.addViewController("/c/*").setViewName("forward:/index.html");            // the QR at the venue opens /c/<code>
    }
}
