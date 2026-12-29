package pl.pz.supplyblockchain.infrastructure.json;

import java.io.IOException;
import java.util.Arrays;
import org.erdtman.jcs.JsonCanonicalizer;
import org.springframework.stereotype.Component;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;
import pl.pz.supplyblockchain.application.ports.CanonicalReport;
import pl.pz.supplyblockchain.application.ports.DocumentCanonicalizer;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class JcsDocumentCanonicalizer implements DocumentCanonicalizer {

    private final ObjectMapper objectMapper;

    public JcsDocumentCanonicalizer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public CanonicalReport canonicalize(JsonNode document) {
        if (document == null || !document.isObject()) {
            throw new DomainException(ErrorCode.SCHEMA_VIOLATION, "document must be a JSON object");
        }
        try {
            byte[] raw = objectMapper.writeValueAsBytes(document);
            return fromRaw(raw);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof DomainException domain) {
                throw domain;
            }
            throw invalid("document could not be canonicalized: " + exception.getMessage());
        }
    }

    @Override
    public CanonicalReport canonicalizeStrict(byte[] documentBytes) {
        if (documentBytes == null || documentBytes.length == 0) {
            throw invalid("document bytes are empty");
        }
        try {
            JsonNode parsed = objectMapper.readTree(documentBytes);
            if (parsed == null || !parsed.isObject()) {
                throw invalid("document must be a JSON object");
            }
            byte[] canonical = new JsonCanonicalizer(documentBytes).getEncodedUTF8();
            if (!Arrays.equals(canonical, documentBytes)) {
                throw invalid("document is not in canonical JCS form");
            }
            String hash = Numeric.toHexString(Hash.sha3(canonical));
            return new CanonicalReport(canonical, hash);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof DomainException domain) {
                throw domain;
            }
            throw invalid("document could not be canonicalized: " + exception.getMessage());
        }
    }

    private static CanonicalReport fromRaw(byte[] raw) throws IOException {
        byte[] canonical = new JsonCanonicalizer(raw).getEncodedUTF8();
        String hash = Numeric.toHexString(Hash.sha3(canonical));
        return new CanonicalReport(canonical, hash);
    }

    private static DomainException invalid(String message) {
        return new DomainException(ErrorCode.SCHEMA_VIOLATION, message);
    }
}
