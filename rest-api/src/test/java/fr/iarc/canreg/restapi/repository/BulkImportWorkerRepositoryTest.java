package fr.iarc.canreg.restapi.repository;


import fr.iarc.canreg.restapi.model.BulkImportWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;


@ActiveProfiles({"junit"})
@DataJpaTest
//@SpringBootTest(classes={BulkImportWorkerRepository.class})
class BulkImportWorkerRepositoryTest {

    @Autowired
    BulkImportWorkerRepository bulkImportWorkerRepository;

    @Test
    void saveTest(){
        BulkImportWorker worker = new BulkImportWorker();
        long workerId = bulkImportWorkerRepository.save(worker).getId();
        assertTrue(bulkImportWorkerRepository.existsById(workerId));
    }

    @Test
    void updateTest(){
        BulkImportWorker worker = new BulkImportWorker();
        long workerId = bulkImportWorkerRepository.save(worker).getId();
        BulkImportWorker workerUpdated = bulkImportWorkerRepository.getReferenceById(workerId);
        workerUpdated.setResult("SUCCESS");
        bulkImportWorkerRepository.save(workerUpdated);
        assertTrue(workerUpdated.getResult().equals(bulkImportWorkerRepository.getReferenceById(workerId).getResult()));

    }

    @Test
    void findByIdTest(){
        BulkImportWorker worker = new BulkImportWorker();
        long workerId = bulkImportWorkerRepository.save(worker).getId();
        BulkImportWorker worker1 = bulkImportWorkerRepository.getReferenceById(workerId);
        assertEquals(worker1, worker);
    }

    @Test
    void findByPublicIdTest(){
        BulkImportWorker worker = new BulkImportWorker();
        BulkImportWorker saved = bulkImportWorkerRepository.save(worker);
        assertNotNull(saved.getPublicId());
        assertFalse(saved.getPublicId().isBlank());
        var found = bulkImportWorkerRepository.findByPublicId(saved.getPublicId());
        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());
    }
}
