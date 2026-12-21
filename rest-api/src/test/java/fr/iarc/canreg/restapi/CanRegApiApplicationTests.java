package fr.iarc.canreg.restapi;

import canreg.common.checks.CheckRecordService;
import canreg.server.database.CanRegDAO;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("junit")
class CanRegApiApplicationTests {

    @MockitoBean
    private CanRegDAO canRegDAO;

    @MockitoBean
    private CheckRecordService checkRecordService;
    
    @Test
    void contextLoads() {
    }

}
