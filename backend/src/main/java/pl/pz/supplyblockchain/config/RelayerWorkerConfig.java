package pl.pz.supplyblockchain.config;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.web3j.crypto.Credentials;
import pl.pz.supplyblockchain.application.ports.BatchGenealogyRepository;
import pl.pz.supplyblockchain.application.ports.CommandLeaseRepository;
import pl.pz.supplyblockchain.application.ports.CommandLifecycleRepository;
import pl.pz.supplyblockchain.application.ports.CommandPayloadRepository;
import pl.pz.supplyblockchain.application.ports.CommandRepository;
import pl.pz.supplyblockchain.application.ports.CommandSubmissionRepository;
import pl.pz.supplyblockchain.application.ports.ConfirmedBlockTimeSource;
import pl.pz.supplyblockchain.application.ports.DocumentCanonicalizer;
import pl.pz.supplyblockchain.application.ports.QaApprovalRepository;
import pl.pz.supplyblockchain.application.ports.RelayerChainGateway;
import pl.pz.supplyblockchain.application.ports.ReportStorage;
import pl.pz.supplyblockchain.application.ports.RetryCounterRepository;
import pl.pz.supplyblockchain.application.ports.RoleRegistry;
import pl.pz.supplyblockchain.application.ports.StageCompletionVerifier;
import pl.pz.supplyblockchain.application.ports.StationCertificateRepository;
import pl.pz.supplyblockchain.application.ports.StationCertificateVerifier;
import pl.pz.supplyblockchain.application.ports.SubmittedRecoveryRepository;
import pl.pz.supplyblockchain.application.ports.TransactionAttemptRepository;
import pl.pz.supplyblockchain.infrastructure.blockchain.CompleteStageCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.CreateBatchCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.Eip1559TransactionSigner;
import pl.pz.supplyblockchain.infrastructure.blockchain.LinkComponentsCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.RecallBatchCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.RecordTransitCheckpointCallEncoder;
import pl.pz.supplyblockchain.infrastructure.blockchain.RelayerTransactionSender;
import pl.pz.supplyblockchain.infrastructure.queue.RelayerWorker;

@Configuration
@EnableScheduling
public class RelayerWorkerConfig {

    @Bean
    @ConditionalOnProperty(
            prefix = "supplychain.relayer.worker", name = "enabled", havingValue = "true")
    Credentials relayerCredentials(RelayerWalletProperties properties) {
        if (properties.privateKey() == null || properties.privateKey().isBlank()) {
            throw new IllegalStateException(
                    "supplychain.relayer.private-key is required when the relayer worker is enabled");
        }
        return Credentials.create(properties.privateKey());
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "supplychain.relayer.worker", name = "enabled", havingValue = "true")
    RelayerTransactionSender relayerTransactionSender(
            RelayerChainGateway chainGateway,
            Eip1559TransactionSigner signer,
            CreateBatchCallEncoder createBatchEncoder,
            CompleteStageCallEncoder completeStageEncoder,
            RecordTransitCheckpointCallEncoder transitEncoder,
            LinkComponentsCallEncoder linkComponentsEncoder,
            RecallBatchCallEncoder recallBatchEncoder,
            CommandSubmissionRepository submissionRepository,
            TransactionAttemptRepository attemptRepository,
            ChainProperties chainProperties,
            RelayerProperties relayerProperties,
            RelayerWorkerProperties workerProperties,
            Credentials relayerCredentials) {
        return new RelayerTransactionSender(
                chainGateway,
                signer,
                createBatchEncoder,
                completeStageEncoder,
                transitEncoder,
                linkComponentsEncoder,
                recallBatchEncoder,
                submissionRepository,
                attemptRepository,
                chainProperties,
                relayerProperties,
                workerProperties,
                relayerCredentials);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "supplychain.relayer.worker", name = "enabled", havingValue = "true")
    RelayerWorker relayerWorker(
            CommandLeaseRepository leaseRepository,
            CommandLifecycleRepository lifecycleRepository,
            CommandPayloadRepository payloadRepository,
            CommandRepository commandRepository,
            SubmittedRecoveryRepository recoveryRepository,
            TransactionAttemptRepository attemptRepository,
            ReportStorage reportStorage,
            StationCertificateRepository certificateRepository,
            StationCertificateVerifier certificateVerifier,
            QaApprovalRepository approvalRepository,
            StageCompletionVerifier approvalVerifier,
            RoleRegistry roleRegistry,
            RelayerChainGateway chainGateway,
            ConfirmedBlockTimeSource confirmedBlockTime,
            RelayerTransactionSender sender,
            RetryCounterRepository retryCounter,
            DocumentCanonicalizer documentCanonicalizer,
            ChainProperties chainProperties,
            BatchGenealogyRepository genealogyRepository,
            RelayerWorkerProperties workerProperties,
            Clock clock) {
        return new RelayerWorker(
                leaseRepository,
                lifecycleRepository,
                payloadRepository,
                commandRepository,
                recoveryRepository,
                attemptRepository,
                reportStorage,
                certificateRepository,
                certificateVerifier,
                approvalRepository,
                approvalVerifier,
                roleRegistry,
                chainGateway,
                confirmedBlockTime,
                sender,
                retryCounter,
                documentCanonicalizer,
                chainProperties,
                genealogyRepository,
                workerProperties,
                clock);
    }
}
