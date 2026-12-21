package fr.iarc.canreg.restapi.service;

import canreg.common.checks.CheckRecordService;
import canreg.common.database.Dictionary;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.exception.ServerException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class MetaDataService {
    private static final Logger LOGGER = LoggerFactory.getLogger(MetaDataService.class);
    private static final Pattern SAFE_REGISTRY_CODE = Pattern.compile("^[A-Za-z0-9_-]+$");

    /** The folder in which the registry files are stored. */
    @Value("${registryFilesFolder:}")
    private String registryFilesFolder;

    /** The configured registry code for this API instance. */
    @Value("${registryCode:}")
    private String configuredRegistryCode;

    @Autowired
    private CanRegDAO canRegDAO;

    @Autowired
    private CheckRecordService checkRecordService;

    /**
     * Returns the content of the XML file for the registry code.<br>
     * The file "registryCode" + ".xml" is read from the configured folder "registryFilesFolder".<br>
     * Returns null if the file cannot be found or does not match the configured registry code.
     * @param registryCode registry code, like "TRN"
     * @return file content or null if not found
     */
    public String getXmlRegistryFileContent(String registryCode) {
        if (registryCode == null || !SAFE_REGISTRY_CODE.matcher(registryCode).matches()) {
            throw new IllegalArgumentException("Invalid registry code");
        }
        if (configuredRegistryCode != null
                && !configuredRegistryCode.isBlank()
                && !configuredRegistryCode.equals(registryCode)) {
            return null;
        }

        Path baseDir = Paths.get(registryFilesFolder).toAbsolutePath().normalize();
        Path targetPath = baseDir.resolve(registryCode + ".xml").normalize();
        if (!targetPath.startsWith(baseDir)) {
            throw new IllegalArgumentException("Invalid registry code");
        }

        if (!Files.isRegularFile(targetPath)) {
            LOGGER.error("Metadata file cannot be found: {}", targetPath.getFileName());
            return null;
        }

        try {
            Path realBaseDir = baseDir.toRealPath();
            Path realTargetPath = targetPath.toRealPath();
            if (!realTargetPath.startsWith(realBaseDir)) {
                throw new IllegalArgumentException("Invalid registry code");
            }
            List<String> lines = Files.readAllLines(realTargetPath, StandardCharsets.UTF_8);
            return String.join("\n", lines);
        } catch (IOException e) {
            throw new ServerException("Metadata file cannot be read: " + e.getMessage() + " : " + targetPath.getFileName(), e);
        }
    }

    public Map<Integer, Dictionary> getDictionaries() {
        Map<Integer, Dictionary> dictionaryMap = canRegDAO.getDictionary();
        // Update the CheckRecordService
        checkRecordService.setDictionaries(dictionaryMap);
        return dictionaryMap;
    }
    
    public Dictionary getDictionary(Integer id) {
        return getDictionaries().get(id);
    }

}
