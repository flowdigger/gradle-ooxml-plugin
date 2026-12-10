package org.flowdigger.gradle.ooxml;

import jakarta.xml.bind.JAXBException;
import org.flowdigger.gradle.ooxml.canonical.CanonicalDocument;
import org.flowdigger.xir.XirSerializer;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Serializes canonical model objects to canonical S-expression syntax.
 */
final class CanonicalXirSerializer {
    private final CanonicalXmlSerializer xmlSerializer = new CanonicalXmlSerializer();

    void write(CanonicalDocument document, Path outputFile) throws IOException {
        write(document, outputFile, XirSerializer.OutputFormat.BEAUTIFIED);
    }

    void write(CanonicalDocument document, Path outputFile, XirSerializer.OutputFormat format) throws IOException {
        Files.createDirectories(outputFile.getParent());
        try (OutputStream outputStream = Files.newOutputStream(outputFile)) {
            write(document, outputStream, format);
        }
    }

    void write(CanonicalDocument document, OutputStream outputStream) throws IOException {
        write(document, outputStream, XirSerializer.OutputFormat.BEAUTIFIED);
    }

    void write(CanonicalDocument document, OutputStream outputStream, XirSerializer.OutputFormat format) throws IOException {
        final String xml;
        try {
            xml = xmlSerializer.toXml(document);
        } catch (JAXBException e) {
            throw new IOException("Failed to serialize canonical XML", e);
        }
        final SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Exception ignored) {
            // Best effort hardening across parser implementations.
        }

        try {
            final XMLReader reader = factory.newSAXParser().getXMLReader();
            final Writer writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8);
            final XirSerializer serializer = new XirSerializer(
                    writer,
                    format,
                    XirSerializer.SyntaxMode.CANONICAL);
            reader.setContentHandler(serializer);
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", serializer);
            reader.parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new IOException("Failed to serialize canonical S-expression", e);
        }
    }
}
