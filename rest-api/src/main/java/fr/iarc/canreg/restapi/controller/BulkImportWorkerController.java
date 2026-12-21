package fr.iarc.canreg.restapi.controller;

import fr.iarc.canreg.restapi.exception.ServerException;
import fr.iarc.canreg.restapi.model.BulkImportContext;
import fr.iarc.canreg.restapi.model.BulkImportWorker;
import fr.iarc.canreg.restapi.service.AuditLogService;
import fr.iarc.canreg.restapi.service.BulkImportService;
import fr.iarc.canreg.restapi.service.BulkImportWorkerService;
import fr.iarc.canreg.restapi.service.FileStorageService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Principal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/worker")
public class BulkImportWorkerController {

    private static final Logger LOGGER = LoggerFactory.getLogger(BulkImportWorkerController.class);

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private BulkImportService bulkImportService;

    @Autowired
    private BulkImportWorkerService bulkImportWorkerService;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @Value("${bulkUploadDeleteAfterImport:true}")
    private boolean bulkUploadDeleteAfterImport;

    private final AtomicBoolean importRunning = new AtomicBoolean(false);



    // get status
    @GetMapping("/status/{id}")
    public ResponseEntity<String> getBulkImportWorkerStatus(@PathVariable String id, Principal apiUser) {
        Optional<BulkImportWorker> worker = bulkImportWorkerService.getWorkerByPublicId(id);
        if (worker.isEmpty() || !isOwnedBy(worker.get(), apiUser)) {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(worker.get().getStatus(), HttpStatus.OK);
    }

    // get report
    @GetMapping("/report/{id}")
    public ResponseEntity<String> getBulkImportWorkerReport(@PathVariable String id, Principal apiUser) {
        Optional<BulkImportWorker> worker = bulkImportWorkerService.getWorkerByPublicId(id);
        if (worker.isPresent() && isOwnedBy(worker.get(), apiUser)) {
            BulkImportContext bulkImportContext = worker.get().createBulkImportContextFromWorker();
            String report = null;
            try {
                report = Files.readAllLines(bulkImportContext.getReportFilePath(), StandardCharsets.UTF_8).stream().collect(Collectors.joining("\n"));
            } catch (IOException e) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error while reading the report file", e);
            }
            if (auditLogService != null) {
                auditLogService.recordApiEvent(
                        apiUser.getName(),
                        "API_WORKER_REPORT_READ",
                        worker.get().getDataType(),
                        0,
                        "workerId=" + worker.get().getPublicId());
            }
            return new ResponseEntity<>(report, HttpStatus.OK);
        }
        return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    }

    private boolean isOwnedBy(BulkImportWorker worker, Principal apiUser) {
        return apiUser != null
                && apiUser.getName() != null
                && apiUser.getName().equals(worker.getUserName());
    }

    // scheduled task to import csv file
    @Scheduled(cron = "0 */5 * * * *")
    public void scheduledFileImport() {
        if (!importRunning.compareAndSet(false, true)) {
            LOGGER.info("Skipping scheduled import; previous run is still in progress");
            return;
        }
        try {
            // load worker for import
            Optional<BulkImportWorker> workerOpt = bulkImportWorkerService.getOldestWorkerWaiting();
            if (workerOpt.isEmpty()) {
                return;
            }
            BulkImportWorker worker = workerOpt.get();
            BulkImportContext bulkImportContext = worker.createBulkImportContextFromWorker();
            LOGGER.info("Starting import {} uploaded by user {}",
                    bulkImportContext.getOriginalFileName(), bulkImportContext.getUserName());
            worker.setStatus(BulkImportWorker.IN_PROGRESS);
            bulkImportWorkerService.createOrUpdate(worker);

            try {
                LOGGER.info("Ready to import csv file: {}", bulkImportContext.getOriginalFileName());
                bulkImportService.importFile(bulkImportContext);
                worker.setStatus(BulkImportWorker.FINISHED);
                worker.setMessage(null);
                bulkImportWorkerService.createOrUpdate(worker);
            } catch (RuntimeException e) {
                LOGGER.error("Bulk import worker {} failed: {}", worker.getId(), e.getMessage(), e);
                worker.setStatus(BulkImportWorker.ERROR);
                worker.setMessage(e.getMessage());
                bulkImportWorkerService.createOrUpdate(worker);
            } finally {
                if (bulkUploadDeleteAfterImport) {
                    fileStorageService.deleteUploadFileQuietly(bulkImportContext.getInputFilePath());
                }
            }
        } finally {
            importRunning.set(false);
        }
    }


}
