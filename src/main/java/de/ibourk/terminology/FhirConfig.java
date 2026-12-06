package de.ibourk.terminology;

import de.ibourk.terminology.fhir.FhirServlet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class FhirConfig {

    @Bean
    TerminologyRegistry terminologyRegistry(@Value("${terminology.release-dir:}") String releaseDir) throws IOException {
        if (releaseDir.isBlank()) return new TerminologyRegistry(null);
        Path dir = Path.of(releaseDir);
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("terminology.release-dir is not a folder: " + dir.toAbsolutePath());
        }
        return new TerminologyRegistry(dir);
    }

    @Bean
    ServletRegistrationBean<FhirServlet> fhirServlet(TerminologyRegistry registry) {
        ServletRegistrationBean<FhirServlet> bean = new ServletRegistrationBean<>(new FhirServlet(registry), "/fhir/*");
        bean.setLoadOnStartup(1);
        return bean;
    }
}
