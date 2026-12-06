package de.ibourk.terminology;

import de.ibourk.terminology.fhir.FhirServlet;
import de.ibourk.terminology.load.TerminologyLoader;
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
    TerminologyStore terminologyStore(@Value("${terminology.release-dir:}") String releaseDir) throws IOException {
        if (releaseDir.isBlank()) return TerminologyLoader.load(null);
        Path dir = Path.of(releaseDir);
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("terminology.release-dir is not a folder: " + dir.toAbsolutePath());
        }
        return TerminologyLoader.load(dir);
    }

    @Bean
    ServletRegistrationBean<FhirServlet> fhirServlet(TerminologyStore store) {
        ServletRegistrationBean<FhirServlet> bean = new ServletRegistrationBean<>(new FhirServlet(store), "/fhir/*");
        bean.setLoadOnStartup(1);
        return bean;
    }
}
