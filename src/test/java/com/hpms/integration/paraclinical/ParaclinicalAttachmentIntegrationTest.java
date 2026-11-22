package com.hpms.integration.paraclinical;

import com.jayway.jsonpath.JsonPath;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Result files end to end (UC-CLS-03, REQ-PARAC-04) against the in-memory store: the browser's upload is simulated by
 * putting bytes under the key the backend handed out, then the backend's verification is exercised for real.
 */
class ParaclinicalAttachmentIntegrationTest extends AbstractParaclinicalIntegrationTest {

    private static final long MB = 1024L * 1024L;

    @Autowired private MediaAttachmentRepository attachmentRepository;
    @Autowired private JdbcTemplate jdbc;

    /** A line a technician has taken, ready for a result. */
    private record Line(Staff doctor, Staff technician, String encounterId, String detailId, String orderId) {
    }

    private Line startedLine() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, IMG_XRAY, LAB_CBC);
        String detailId = detailIds(orderId).get(0);
        accept(technician, detailId).andExpect(status().isOk());
        return new Line(doctor, technician, encounterId, detailId, orderId);
    }

    // ------------------------------------------------------------------
    // The way in: initiate -> upload -> complete
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A small PDF should be sent in one request and become an attachment once verified")
    void singleUpload() throws Exception {
        Line line = startedLine();
        byte[] pdf = pdf(2048);

        Data upload = initiate(line.technician(), line.detailId(), "ketqua.pdf", "application/pdf", pdf.length)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.mode").value("SINGLE"))
                .andExpect(jsonPath("$.data.headers['Content-Type']").value("application/pdf"))
                .andExpect(jsonPath("$.data.url").isNotEmpty())
                .andReturn().getResponse().getContentAsString().transform(this::data);
        String key = upload.get("key").asText();
        assertThat(key).startsWith("test/paraclinical/" + line.detailId() + "/").endsWith(".pdf");
        assertThat(storage.keys()).isEmpty();

        storage.putObject(key, pdf, "application/pdf");
        complete(line.technician(), line.detailId(), key, "ketqua.pdf", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fileName").value("ketqua.pdf"))
                .andExpect(jsonPath("$.data.mimeType").value("application/pdf"))
                .andExpect(jsonPath("$.data.sizeBytes").value(pdf.length))
                .andExpect(jsonPath("$.data.uploadedByStaffId").value(line.technician().staffId()));

        MediaAttachment saved = attachmentRepository.findAll().getFirst();
        assertThat(saved.getFilePath()).isEqualTo(key);
        assertThat(saved.getSha256Hash()).hasSize(64);
        assertThat(storage.exists(key)).isTrue();
        assertThat(audits("ADD", saved.getAttachmentId())).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains(saved.getSha256Hash()).doesNotContain("ketqua");
        });
    }

    @Test
    @DisplayName("A DICOM key-image above the part size should be sent as numbered parts and joined on completion")
    void multipartUpload() throws Exception {
        Line line = startedLine();
        byte[] dicom = dicom(4096);

        Data upload = initiate(line.technician(), line.detailId(), "slice.dcm", "application/dicom", 25 * MB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("MULTIPART"))
                .andExpect(jsonPath("$.data.partSizeBytes").value(10 * MB))
                .andExpect(jsonPath("$.data.parts.length()").value(3))
                .andExpect(jsonPath("$.data.parts[0].partNumber").value(1))
                .andExpect(jsonPath("$.data.parts[2].partNumber").value(3))
                .andReturn().getResponse().getContentAsString().transform(this::data);
        String key = upload.get("key").asText();
        String uploadId = upload.get("uploadId").asText();
        assertThat(key).endsWith(".dcm");

        storage.upload(key, dicom, "application/dicom");
        completeParts(line.technician(), line.detailId(), key, "slice.dcm", uploadId,
                "[{\"partNumber\":3,\"eTag\":\"c\"},{\"partNumber\":1,\"eTag\":\"a\"},{\"partNumber\":2,\"eTag\":\"b\"}]")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mimeType").value("application/dicom"));

        assertThat(storage.exists(key)).isTrue();
        assertThat(storage.openUploadIds()).isEmpty();
    }

    @Test
    @DisplayName("A bad part list should be refused with 400 before the store is asked to join anything")
    void badPartList() throws Exception {
        Line line = startedLine();
        Data upload = initiate(line.technician(), line.detailId(), "slice.dcm", "application/dicom", 25 * MB)
                .andReturn().getResponse().getContentAsString().transform(this::data);
        String key = upload.get("key").asText();
        String uploadId = upload.get("uploadId").asText();

        completeParts(line.technician(), line.detailId(), key, "slice.dcm", uploadId, "[]")
                .andExpect(status().isBadRequest());
        completeParts(line.technician(), line.detailId(), key, "slice.dcm", uploadId,
                "[{\"partNumber\":1,\"eTag\":\"a\"},{\"partNumber\":1,\"eTag\":\"b\"}]")
                .andExpect(status().isBadRequest());
        completeParts(line.technician(), line.detailId(), key, "slice.dcm", uploadId,
                "[{\"partNumber\":0,\"eTag\":\"a\"}]")
                .andExpect(status().isBadRequest());

        assertThat(attachmentRepository.count()).isZero();
    }

    // ------------------------------------------------------------------
    // Refused before any byte is sent
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A type that is not PDF, JPEG, PNG or DICOM, or a name that disagrees with it, should be refused with 422")
    void unsupportedTypeIsRefused() throws Exception {
        Line line = startedLine();

        initiate(line.technician(), line.detailId(), "x.html", "text/html", 100)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("CLS_012"));
        initiate(line.technician(), line.detailId(), "virus.exe", "application/pdf", 100)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("CLS_012"));
        initiate(line.technician(), line.detailId(), "run.sh", "application/x-sh", 100)
                .andExpect(status().isUnprocessableEntity());
        initiate(line.technician(), line.detailId(), "ok.JPG", "image/jpeg", 100).andExpect(status().isOk());
        initiate(line.technician(), line.detailId(), "ok.jpeg", "image/jpeg", 100).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A file above its ceiling should be refused with 422 naming the limit, a zero size with 400")
    void tooLargeIsRefused() throws Exception {
        Line line = startedLine();

        initiate(line.technician(), line.detailId(), "a.pdf", "application/pdf", 10 * MB).andExpect(status().isOk());
        initiate(line.technician(), line.detailId(), "a.pdf", "application/pdf", 10 * MB + 1)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_013"))
                .andExpect(jsonPath("$.message").value("Tệp vượt quá dung lượng tối đa cho phép 10 MB"));
        initiate(line.technician(), line.detailId(), "a.png", "image/png", 11 * MB).andExpect(status().isUnprocessableEntity());
        initiate(line.technician(), line.detailId(), "a.dcm", "application/dicom", 100 * MB).andExpect(status().isOk());
        initiate(line.technician(), line.detailId(), "a.dcm", "application/dicom", 100 * MB + 1)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Tệp vượt quá dung lượng tối đa cho phép 100 MB"));
        initiate(line.technician(), line.detailId(), "a.pdf", "application/pdf", 0).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Files that would take the order past its total ceiling, or a line past 20 files, should be refused")
    void quotasAreEnforced() throws Exception {
        Line line = startedLine();
        attach(line.detailId(), 240 * MB);

        initiate(line.technician(), line.detailId(), "a.dcm", "application/dicom", 10 * MB).andExpect(status().isOk());
        initiate(line.technician(), line.detailId(), "a.dcm", "application/dicom", 10 * MB + 1)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_014"));

        for (int i = 0; i < 19; i++) {
            attach(line.detailId(), 1);
        }
        initiate(line.technician(), line.detailId(), "a.pdf", "application/pdf", 10)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_019"));
    }

    @Test
    @DisplayName("Only the technician who took a line in progress may announce a file for it")
    void onlyTheAssignedTechnicianMayUpload() throws Exception {
        Line line = startedLine();
        String waiting = detailIds(line.orderId()).get(1);

        initiate(line.doctor(), line.detailId(), "a.pdf", "application/pdf", 10)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_010"))
                .andExpect(jsonPath("$.message").value("Bác sĩ không được phép sửa kết quả do Kỹ thuật viên nhập"));
        initiate(staff("NURSE"), line.detailId(), "a.pdf", "application/pdf", 10)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_021"));
        initiate(technician(), line.detailId(), "a.pdf", "application/pdf", 10)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_011"));
        initiate(line.technician(), waiting, "a.pdf", "application/pdf", 10)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));
        initiate(line.technician(), "CTCLS-26-9999", "a.pdf", "application/pdf", 10)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLS_005"));

        assertThat(audits("ADD", line.detailId())).hasSize(3)
                .allSatisfy(entry -> assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
        assertThat(storage.keys()).isEmpty();
    }

    // ------------------------------------------------------------------
    // The backend does not trust what the browser says it sent
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A program renamed to a PDF should be rejected on completion and deleted from the store")
    void disguisedProgramIsDeleted() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "report.pdf", "application/pdf");
        storage.putObject(key, "MZ\u0090\u0000 this is a windows program".getBytes(StandardCharsets.ISO_8859_1),
                "application/pdf");

        complete(line.technician(), line.detailId(), key, "report.pdf", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_017"));

        assertThat(attachmentRepository.count()).isZero();
        assertThat(storage.exists(key)).isFalse();
        assertThat(storage.deletedKeys()).containsExactly(key);
    }

    @Test
    @DisplayName("A file whose real format differs from the declared one should be rejected and deleted")
    void declaredTypeMustMatchContent() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "scan.jpg", "image/jpeg");
        storage.putObject(key, pdf(500), "image/jpeg");

        complete(line.technician(), line.detailId(), key, "scan.jpg", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_017"));

        assertThat(storage.exists(key)).isFalse();
    }

    @Test
    @DisplayName("An uploaded object above the ceiling should be rejected and deleted without being fingerprinted")
    void oversizedObjectIsDeleted() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "big.pdf", "application/pdf");
        storage.putObject(key, pdf((int) (10 * MB + 1)), "application/pdf");

        complete(line.technician(), line.detailId(), key, "big.pdf", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_013"));

        assertThat(storage.exists(key)).isFalse();
        assertThat(attachmentRepository.count()).isZero();
    }

    @Test
    @DisplayName("Completing without having uploaded anything should answer 422 and change nothing")
    void nothingUploaded() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");

        complete(line.technician(), line.detailId(), key, "x.pdf", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_015"));

        assertThat(attachmentRepository.count()).isZero();
    }

    @Test
    @DisplayName("A key of another service line, another environment or with a climbing path should be refused with 400 and nothing deleted")
    void foreignKeysAreRefused() throws Exception {
        Line line = startedLine();
        String otherLine = detailIds(line.orderId()).get(1);
        String file = UUID.randomUUID() + ".pdf";
        String[] foreign = {
                "test/paraclinical/" + otherLine + "/" + file,
                "prod/paraclinical/" + line.detailId() + "/" + file,
                "test/paraclinical/" + line.detailId() + "/../" + otherLine + "/" + file,
                "test/paraclinical/" + line.detailId() + "/secret.pdf",
                "other-bucket-object"
        };
        for (String key : foreign) {
            storage.putObject(key, pdf(100), "application/pdf");
            complete(line.technician(), line.detailId(), key, "x.pdf", null)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("CLS_016"));
            assertThat(storage.exists(key)).as("object %s must be left alone", key).isTrue();
        }
        assertThat(storage.deletedKeys()).isEmpty();
        assertThat(attachmentRepository.count()).isZero();
    }

    @Test
    @DisplayName("Completing the same upload again should answer 200 with the same attachment and the replay header")
    void completeTwiceIsReplayed() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null)
                .andExpect(status().isCreated()).andExpect(header().doesNotExist("Idempotent-Replayed"));
        String attachmentId = attachmentRepository.findAll().getFirst().getAttachmentId();

        complete(line.technician(), line.detailId(), key, "x.pdf", null)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.attachmentId").value(attachmentId));

        assertThat(storage.exists(key)).isTrue();
        assertThat(storage.deletedKeys()).isEmpty();
        assertThat(attachmentRepository.count()).isEqualTo(1);
        assertThat(audits("ADD", attachmentId)).as("a replay writes no audit entry").hasSize(1);
    }

    @Test
    @DisplayName("A completion retried after the result was saved should still be answered, not refused as a finished line")
    void completeReplayedAfterTheResultIsSaved() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null).andExpect(status().isCreated());
        saveResult(line.technician(), line.detailId(), "HGB 145 g/L", null).andExpect(status().isOk());

        complete(line.technician(), line.detailId(), key, "x.pdf", null)
                .andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));
        assertThat(storage.exists(key)).isTrue();
    }

    @Test
    @DisplayName("Another technician or the key of another line completing an attached file is not a replay")
    void attachedFileIsNotReplayedToOthers() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null).andExpect(status().isCreated());
        String otherLine = detailIds(line.orderId()).get(1);
        accept(line.technician(), otherLine).andExpect(status().isOk());

        complete(technician(), line.detailId(), key, "x.pdf", null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_011"));
        complete(line.technician(), otherLine, key, "x.pdf", null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLS_016"));

        assertThat(storage.exists(key)).isTrue();
        assertThat(attachmentRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Two identical completions at the same moment should attach the file once and never delete it")
    void simultaneousCompletions() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> completion = () ->
                    complete(line.technician(), line.detailId(), key, "x.pdf", null).andReturn().getResponse().getStatus();
            java.util.concurrent.Future<Integer> first = pool.submit(completion);
            java.util.concurrent.Future<Integer> second = pool.submit(completion);
            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(attachmentRepository.count()).isEqualTo(1);
        assertThat(storage.exists(key)).as("the attached file must survive the race").isTrue();
        assertThat(storage.deletedKeys()).isEmpty();
    }

    @Test
    @DisplayName("A multipart upload the store has already joined should be accepted when its completion is retried")
    void alreadyJoinedUploadIsAccepted() throws Exception {
        Line line = startedLine();
        String body = initiate(line.technician(), line.detailId(), "slice.dcm", "application/dicom", 25 * MB)
                .andReturn().getResponse().getContentAsString();
        String key = data(body).get("key").asText();
        String uploadId = data(body).get("uploadId").asText();
        storage.upload(key, dicom(4096), "application/dicom");
        // the first completion reached the store and joined the parts, but its answer never reached the backend
        storage.completeMultipartUpload(key, uploadId, java.util.List.of(new com.hpms.service.storage.UploadedPart(1, "a"),
                new com.hpms.service.storage.UploadedPart(2, "b"), new com.hpms.service.storage.UploadedPart(3, "c")));

        completeParts(line.technician(), line.detailId(), key, "slice.dcm", uploadId,
                "[{\"partNumber\":1,\"eTag\":\"a\"},{\"partNumber\":2,\"eTag\":\"b\"},{\"partNumber\":3,\"eTag\":\"c\"}]")
                .andExpect(status().isCreated());

        assertThat(attachmentRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A view URL asked for through the wrong service line should answer 404")
    void downloadThroughTheWrongLine() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null).andExpect(status().isCreated());
        String attachmentId = attachmentRepository.findAll().getFirst().getAttachmentId();
        String otherLine = detailIds(line.orderId()).get(1);

        download(line.doctor(), otherLine, attachmentId).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLS_018"));
        download(line.doctor(), line.detailId(), attachmentId).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A file name with path separators or control characters should be stored harmless")
    void fileNameIsSanitised() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");

        complete(line.technician(), line.detailId(), key, "..\\\\..\\\\etc/passwd\\u0007.pdf", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fileName").value(".._.._etc_passwd_.pdf"));
    }

    @Test
    @DisplayName("When the store is unreachable, announcing a file should answer 503 and leave no trace")
    void storeOutage() throws Exception {
        Line line = startedLine();
        storage.setUnavailable(true);

        initiate(line.technician(), line.detailId(), "x.pdf", "application/pdf", 100)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYS_013"));

        assertThat(attachmentRepository.count()).isZero();
    }

    // ------------------------------------------------------------------
    // Abort, delete, view
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Giving up a multipart upload should discard it; a key that is not the line's own is refused")
    void abortUpload() throws Exception {
        Line line = startedLine();
        Data upload = initiate(line.technician(), line.detailId(), "slice.dcm", "application/dicom", 25 * MB)
                .andReturn().getResponse().getContentAsString().transform(this::data);
        String key = upload.get("key").asText();
        String uploadId = upload.get("uploadId").asText();
        assertThat(storage.openUploadIds()).containsExactly(uploadId);

        mockMvc.perform(post("/api/v1/paraclinical/details/" + line.detailId() + "/attachments/abort")
                        .header("Authorization", "Bearer " + line.technician().token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"prod/x/y.dcm\",\"uploadId\":\"" + uploadId + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(storage.openUploadIds()).containsExactly(uploadId);

        mockMvc.perform(post("/api/v1/paraclinical/details/" + line.detailId() + "/attachments/abort")
                        .header("Authorization", "Bearer " + line.technician().token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"" + key + "\",\"uploadId\":\"" + uploadId + "\"}"))
                .andExpect(status().isOk());
        assertThat(storage.openUploadIds()).isEmpty();
    }

    @Test
    @DisplayName("Removing an attachment should delete the row and the stored file, and be audited")
    void deleteAttachment() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null).andExpect(status().isCreated());
        String attachmentId = attachmentRepository.findAll().getFirst().getAttachmentId();

        mockMvc.perform(delete("/api/v1/paraclinical/details/" + line.detailId() + "/attachments/" + attachmentId)
                        .header("Authorization", "Bearer " + technician().token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_011"));
        assertThat(attachmentRepository.count()).isEqualTo(1);

        mockMvc.perform(delete("/api/v1/paraclinical/details/" + line.detailId() + "/attachments/" + attachmentId)
                        .header("Authorization", "Bearer " + line.technician().token()))
                .andExpect(status().isOk());

        assertThat(attachmentRepository.count()).isZero();
        assertThat(storage.exists(key)).isFalse();
        assertThat(audits("DELETE", attachmentId)).singleElement()
                .satisfies(entry -> assertThat(entry.getOutcome()).isEqualTo("SUCCESS"));

        mockMvc.perform(delete("/api/v1/paraclinical/details/" + line.detailId() + "/attachments/" + attachmentId)
                        .header("Authorization", "Bearer " + line.technician().token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLS_018"));
    }

    @Test
    @DisplayName("A file may be viewed through a short-lived URL by technicians and the examining doctor only")
    void downloadUrl() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "ketqua.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "ketqua.pdf", null).andExpect(status().isCreated());
        String attachmentId = attachmentRepository.findAll().getFirst().getAttachmentId();

        download(line.doctor(), line.detailId(), attachmentId)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.url").value(org.hamcrest.Matchers.containsString(key)))
                .andExpect(jsonPath("$.data.fileName").value("ketqua.pdf"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300));
        download(line.technician(), line.detailId(), attachmentId).andExpect(status().isOk());
        download(technician(), line.detailId(), attachmentId).andExpect(status().isOk());

        download(doctor(), line.detailId(), attachmentId).andExpect(status().isForbidden());
        download(staff("NURSE"), line.detailId(), attachmentId).andExpect(status().isForbidden());
        download(line.doctor(), line.detailId(), "att_missing").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLS_018"));

        assertThat(audits("VIEW", attachmentId)).hasSize(5);
    }

    // ------------------------------------------------------------------
    // A finished result cannot be rewritten, not even by the database owner's own code
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The database should refuse to change a completed line or its files")
    void completedLineIsImmutable() throws Exception {
        Line line = startedLine();
        String key = issuedKey(line, "x.pdf", "application/pdf");
        storage.putObject(key, pdf(100), "application/pdf");
        complete(line.technician(), line.detailId(), key, "x.pdf", null).andExpect(status().isCreated());
        jdbc.update("update paraclinical_order_detail set detail_status = 'COMPLETED' where detail_id = ?", line.detailId());

        assertThatThrownBy(() -> jdbc.update(
                "update paraclinical_order_detail set quantitative_result = 'edited' where detail_id = ?", line.detailId()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from paraclinical_order_detail where detail_id = ?", line.detailId()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from media_attachment where detail_id = ?", line.detailId()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into media_attachment (attachment_id, detail_id, original_file_name, stored_file_name, file_path,"
                        + " mime_type, file_size_bytes) values ('att_x', ?, 'a', 'a', 'k', 'application/pdf', 1)",
                line.detailId())).isInstanceOf(DataAccessException.class);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ResultActions initiate(Staff who, String detailId, String fileName, String contentType, long size)
            throws Exception {
        return mockMvc.perform(post("/api/v1/paraclinical/details/" + detailId + "/attachments/initiate")
                .header("Authorization", "Bearer " + who.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fileName\":\"" + fileName + "\",\"contentType\":\"" + contentType
                        + "\",\"sizeBytes\":" + size + "}"));
    }

    private ResultActions complete(Staff who, String detailId, String key, String fileName, String uploadId)
            throws Exception {
        String upload = uploadId == null ? "" : ",\"uploadId\":\"" + uploadId + "\"";
        return mockMvc.perform(post("/api/v1/paraclinical/details/" + detailId + "/attachments/complete")
                .header("Authorization", "Bearer " + who.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"" + key + "\",\"originalFileName\":\"" + fileName + "\"" + upload + "}"));
    }

    private ResultActions completeParts(Staff who, String detailId, String key, String fileName, String uploadId,
                                        String partsJson) throws Exception {
        return mockMvc.perform(post("/api/v1/paraclinical/details/" + detailId + "/attachments/complete")
                .header("Authorization", "Bearer " + who.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"" + key + "\",\"originalFileName\":\"" + fileName + "\",\"uploadId\":\""
                        + uploadId + "\",\"parts\":" + partsJson + "}"));
    }

    private ResultActions download(Staff who, String detailId, String attachmentId) throws Exception {
        return mockMvc.perform(get("/api/v1/paraclinical/details/" + detailId + "/attachments/" + attachmentId
                + "/download-url")
                .header("Authorization", "Bearer " + who.token()));
    }

    /** The key the backend hands out for a file, as the browser would receive it. */
    private String issuedKey(Line line, String fileName, String contentType) throws Exception {
        String body = initiate(line.technician(), line.detailId(), fileName, contentType, 100)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return data(body).get("key").asText();
    }

    private Data data(String responseBody) {
        return new Data(responseBody);
    }

    /** The {@code data} object of a response, read field by field. */
    private record Data(String body) {
        Text get(String field) {
            return new Text(JsonPath.read(body, "$.data." + field));
        }
    }

    private record Text(Object value) {
        String asText() {
            return String.valueOf(value);
        }
    }

    /** An existing attachment of the given size, stored directly, to use up quota. */
    private void attach(String detailId, long sizeBytes) {
        inTransaction(() -> {
            ParaclinicalOrderDetail detail = entityManager.getReference(ParaclinicalOrderDetail.class, detailId);
            String id = UUID.randomUUID().toString();
            entityManager.persist(MediaAttachment.builder().attachmentId("att_" + id).orderDetail(detail)
                    .originalFileName("old.dcm").storedFileName(id + ".dcm").filePath("test/old/" + id + ".dcm")
                    .mimeType("application/dicom").fileSizeBytes(sizeBytes).build());
            return null;
        });
    }

    private static byte[] pdf(int length) {
        byte[] bytes = new byte[length];
        byte[] magic = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, bytes, 0, Math.min(magic.length, length));
        return bytes;
    }

    private static byte[] dicom(int length) {
        byte[] bytes = new byte[Math.max(length, 132)];
        System.arraycopy("DICM".getBytes(StandardCharsets.US_ASCII), 0, bytes, 128, 4);
        return Arrays.copyOf(bytes, bytes.length);
    }
}
