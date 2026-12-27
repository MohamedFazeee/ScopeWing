package com.scopewing.service;

import com.scopewing.config.AppProperties;
import com.scopewing.model.AnnouncementRecord;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.FundamentalsRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.repository.AnnouncementRepository;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.FundamentalsRepository;
import com.scopewing.repository.PriceDailyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Repeatable CSV importer for company master, daily prices, announcements, and optional fundamentals.
 * All writes use parameterized upsert queries so re-running imports never creates duplicate rows.
 */
@Service
public class DataImportService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataImportService.class);

    private final AppProperties properties;
    private final CompanyRepository companyRepository;
    private final PriceDailyRepository priceDailyRepository;
    private final AnnouncementRepository announcementRepository;
    private final FundamentalsRepository fundamentalsRepository;

    public DataImportService(
            AppProperties properties,
            CompanyRepository companyRepository,
            PriceDailyRepository priceDailyRepository,
            AnnouncementRepository announcementRepository,
            FundamentalsRepository fundamentalsRepository
    ) {
        this.properties = properties;
        this.companyRepository = companyRepository;
        this.priceDailyRepository = priceDailyRepository;
        this.announcementRepository = announcementRepository;
        this.fundamentalsRepository = fundamentalsRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.importSyntheticData()) {
            return;
        }
        try {
            ImportSummary summary = importSyntheticSeedData();
            log.info("Synthetic seed import complete: companies={}, prices={}, announcements={}, fundamentals={}",
                    summary.companies(), summary.prices(), summary.announcements(), summary.fundamentals());
        } catch (Exception ex) {
            log.warn("Synthetic seed import skipped because database is unavailable: {}", ex.getClass().getSimpleName());
        }
    }

    public ImportSummary importSyntheticSeedData() throws IOException {
        int companies = importCompaniesCsv("data/synthetic/companies_synthetic.csv");
        int prices = importPricesCsv("data/synthetic/prices_synthetic.csv");
        int announcements = importAnnouncementsCsv("data/synthetic/announcements_synthetic.csv");
        int fundamentals = importFundamentalsCsv("data/synthetic/fundamentals_synthetic.csv");
        return new ImportSummary(companies, prices, announcements, fundamentals);
    }

    public int importCompaniesCsv(String classpathLocation) throws IOException {
        int count = 0;
        for (String[] cols : readCsv(classpathLocation)) {
            if (cols.length < 8) {
                continue;
            }
            CompanyRecord record = new CompanyRecord(
                    cols[0].trim().toUpperCase(),
                    emptyToNull(cols[1]),
                    cols[2].trim(),
                    cols[3].trim().toUpperCase(),
                    cols[4].trim().toUpperCase(),
                    Boolean.parseBoolean(cols[5].trim()),
                    cols[6].trim(),
                    emptyToNull(cols[7]),
                    null
            );
            companyRepository.upsert(record);
            count++;
        }
        return count;
    }

    public int importPricesCsv(String classpathLocation) throws IOException {
        int count = 0;
        for (String[] cols : readCsv(classpathLocation)) {
            if (cols.length < 10) {
                continue;
            }
            PriceDailyRecord record = new PriceDailyRecord(
                    cols[0].trim().toUpperCase(),
                    LocalDate.parse(cols[1].trim()),
                    new BigDecimal(cols[2].trim()),
                    new BigDecimal(cols[3].trim()),
                    new BigDecimal(cols[4].trim()),
                    new BigDecimal(cols[5].trim()),
                    Long.parseLong(cols[6].trim()),
                    Boolean.parseBoolean(cols[7].trim()),
                    cols[8].trim(),
                    emptyToNull(cols[9])
            );
            priceDailyRepository.upsert(record);
            count++;
        }
        return count;
    }

    public int importAnnouncementsCsv(String classpathLocation) throws IOException {
        int count = 0;
        for (String[] cols : readCsv(classpathLocation)) {
            if (cols.length < 6) {
                continue;
            }
            AnnouncementRecord record = new AnnouncementRecord(
                    cols[0].trim().toUpperCase(),
                    Instant.parse(cols[1].trim()),
                    cols[2].trim(),
                    cols[3].trim(),
                    cols[4].trim(),
                    Boolean.parseBoolean(cols[5].trim())
            );
            announcementRepository.upsert(record);
            count++;
        }
        return count;
    }

    public int importFundamentalsCsv(String classpathLocation) throws IOException {
        int count = 0;
        for (String[] cols : readCsv(classpathLocation)) {
            if (cols.length < 12) {
                continue;
            }
            FundamentalsRecord record = new FundamentalsRecord(
                    cols[0].trim().toUpperCase(),
                    cols[1].trim(),
                    parseOptionalDecimal(cols[2]),
                    parseOptionalDecimal(cols[3]),
                    parseOptionalDecimal(cols[4]),
                    parseOptionalDecimal(cols[5]),
                    parseOptionalDecimal(cols[6]),
                    parseOptionalDecimal(cols[7]),
                    parseOptionalDecimal(cols[8]),
                    cols[9].trim(),
                    emptyToNull(cols[10]),
                    Boolean.parseBoolean(cols[11].trim()),
                    null
            );
            fundamentalsRepository.upsert(record);
            count++;
        }
        return count;
    }

    private List<String[]> readCsv(String classpathLocation) throws IOException {
        ClassPathResource resource = new ClassPathResource(classpathLocation);
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) {
                return rows;
            }
            if (header.startsWith("\uFEFF")) {
                header = header.substring(1);
            }
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                rows.add(parseCsvLine(line));
            }
        }
        return rows;
    }

    static String[] parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields.toArray(new String[0]);
    }

    private static BigDecimal parseOptionalDecimal(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.isEmpty() ? null : new BigDecimal(trimmed);
    }

    private static String emptyToNull(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record ImportSummary(int companies, int prices, int announcements, int fundamentals) {}
}
