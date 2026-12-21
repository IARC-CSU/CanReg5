package fr.iarc.canreg.restapi.controller;

import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.security.config.WebSecurityConfig;
import fr.iarc.canreg.restapi.security.service.CanregDbDetailService;
import fr.iarc.canreg.restapi.service.MetaDataService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {MetaDataController.class, CanregDbDetailService.class, WebSecurityConfig.class})
@AutoConfigureMockMvc
@WebMvcTest(properties = {"server.error.include-message=always", "role=API"})
@WithMockUser(value = "apiuser", roles = "API")
class MetaDataControllerTest {

    @MockitoBean
    private CanRegDAO canRegDAO;

    @MockitoBean
    private MetaDataService metaDataService;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void validRegistryCodeReturnsXml() throws Exception {
        Mockito.when(metaDataService.getXmlRegistryFileContent("TRN")).thenReturn("<registry/>");

        mockMvc.perform(MockMvcRequestBuilders.get("/api/meta/system/TRN"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.content().string("<registry/>"));
    }

    @Test
    void unknownRegistryCodeReturnsNotFound() throws Exception {
        Mockito.when(metaDataService.getXmlRegistryFileContent("UNKNOWN")).thenReturn(null);

        mockMvc.perform(MockMvcRequestBuilders.get("/api/meta/system/UNKNOWN"))
                .andExpect(MockMvcResultMatchers.status().isNotFound());
    }

    @Test
    void invalidRegistryCodeReturnsBadRequest() throws Exception {
        Mockito.when(metaDataService.getXmlRegistryFileContent("bad.code"))
                .thenThrow(new IllegalArgumentException("Invalid registry code"));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/meta/system/bad.code"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest());
    }
}
