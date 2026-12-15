package pl.pz.supplyblockchain.application.ports;

import tools.jackson.databind.JsonNode;

/** JCS canonicalization for EU DPP metadata and recall reason documents. */
public interface DocumentCanonicalizer {

    CanonicalReport canonicalize(JsonNode document);

    /**
     * Parses the stored document, verifies that the input already is its canonical JCS form and
     * returns the canonical bytes with their Keccak-256 hash.
     */
    CanonicalReport canonicalizeStrict(byte[] documentBytes);
}
