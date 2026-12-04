package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

class ThoroughProfileTest {

    private static Document pom() throws Exception {
        try (var in = Files.newInputStream(RepoPaths.root().resolve("pom.xml"))) {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
        }
    }

    private static String xpath(Document doc, String expression) throws Exception {
        return (String) XPathFactory.newInstance().newXPath().evaluate(expression, doc, XPathConstants.STRING);
    }

    @Test
    void thoroughProfileSetsTheProperty() throws Exception {
        Document pom = pom();
        assertThat(xpath(pom, "/project/profiles/profile[id='thorough']/properties/*[local-name()='seance.thorough']"))
                .isEqualTo("true");
    }

    @Test
    void defaultValueIsFalse() throws Exception {
        assertThat(xpath(pom(), "/project/properties/*[local-name()='seance.thorough']")).isEqualTo("false");
    }

    @Test
    void surefirePassesThePropertyToTests() throws Exception {
        String value = xpath(pom(), "/project/build/pluginManagement/plugins/plugin[artifactId='maven-surefire-plugin']"
                + "/configuration/systemPropertyVariables/*[local-name()='seance.thorough']");
        assertThat(value).isEqualTo("${seance.thorough}");
    }
}
