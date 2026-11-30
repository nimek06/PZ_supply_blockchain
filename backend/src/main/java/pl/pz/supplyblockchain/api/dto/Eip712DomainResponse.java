package pl.pz.supplyblockchain.api.dto;

public record Eip712DomainResponse(
        String name, String version, long chainId, String verifyingContract) {
}
