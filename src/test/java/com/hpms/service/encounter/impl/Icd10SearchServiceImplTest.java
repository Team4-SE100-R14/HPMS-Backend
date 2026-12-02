package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.Icd10SuggestionResponse;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class Icd10SearchServiceImplTest {

    @Mock private Icd10DiagnosisRepository repository;

    private MutableClock clock;
    private Icd10SearchServiceImpl service;

    private static Icd10Diagnosis code(String code, String nameVi, String nameEn) {
        return Icd10Diagnosis.builder().icd10Code(code).diseaseNameVi(nameVi).diseaseNameEn(nameEn)
                .specialtyGroup("Nhóm").build();
    }

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-27T03:00:00Z"));
        when(repository.findByIsActiveTrue()).thenReturn(List.of(
                code("I11", "Bệnh tim do tăng huyết áp", "Hypertensive heart disease"),
                code("I12", "Bệnh thận do tăng huyết áp", "Hypertensive renal disease"),
                code("J18", "Viêm phổi, tác nhân không xác định", "Pneumonia, organism unspecified"),
                code("J12", "Viêm phổi do virus, chưa được phân loại nơi khác", "Viral pneumonia"),
                code("J06", "Nhiễm trùng đường hô hấp trên cấp ở nhiều nơi", "Acute upper respiratory infections"),
                code("E11", "Bệnh đái tháo đường không phụ thuộc insuline", "Type 2 diabetes mellitus"),
                code("R50", "Sốt không rõ nguyên nhân và khác", "Fever of other and unknown origin")));
        service = new Icd10SearchServiceImpl(repository, clock);
    }

    private List<String> codesFor(String query) {
        return service.search(query, 10).stream().map(Icd10SuggestionResponse::icd10Code).toList();
    }

    @Test
    @DisplayName("A code is found by its letters, in any case, and an exact code comes first")
    void findsByCode() {
        assertThat(codesFor("J18")).containsExactly("J18");
        assertThat(codesFor("j1")).containsExactly("J12", "J18");
        assertThat(codesFor("i1")).containsExactly("I11", "I12");
    }

    @Test
    @DisplayName("A name is found without tone marks, as a doctor types it, and with them")
    void findsByVietnameseNameWithOrWithoutToneMarks() {
        assertThat(codesFor("tang huyet ap")).containsExactly("I11", "I12");
        assertThat(codesFor("Tăng huyết áp")).containsExactly("I11", "I12");
        assertThat(codesFor("viem phoi")).containsExactly("J12", "J18");
        assertThat(codesFor("dai thao duong")).containsExactly("E11");
    }

    @Test
    @DisplayName("An English name is found too")
    void findsByEnglishName() {
        assertThat(codesFor("pneumonia")).containsExactly("J12", "J18");
        assertThat(codesFor("diabetes")).containsExactly("E11");
    }

    @Test
    @DisplayName("Better matches come first: an exact code, then a code prefix, then the start of a name, then a word, "
            + "then anywhere in a name, then the English name")
    void ranking() {
        when(repository.findByIsActiveTrue()).thenReturn(List.of(
                code("C04", "Zzz", "Has ab inside"),
                code("C03", "Cóab dính liền", "Zzz"),
                code("C02", "Có ab ở giữa", "Zzz"),
                code("C01", "Abc đầu tên", "Zzz"),
                code("AB1", "Zzz", "Zzz"),
                code("AB", "Zzz", "Zzz")));
        service = new Icd10SearchServiceImpl(repository, clock);

        assertThat(codesFor("ab")).containsExactly("AB", "AB1", "C01", "C02", "C03", "C04");
    }

    @Test
    @DisplayName("Fewer than two letters or digits is refused with SYS_006, whatever else is typed")
    void tooShortIsRefused() {
        for (String query : new String[] {"", " ", "a", " a ", "--", "..", "- -", "!"}) {
            assertThatThrownBy(() -> service.search(query, 10))
                    .as("query '%s'", query)
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));
        }
        assertThatThrownBy(() -> service.search(null, 10)).isInstanceOf(AppException.class);
        assertThat(codesFor("i1")).isNotEmpty();
    }

    @Test
    @DisplayName("Nothing matching gives an empty list, not an error")
    void noMatch() {
        assertThat(service.search("khongcoma", 10)).isEmpty();
    }

    @Test
    @DisplayName("A suggestion carries the code, both names and the specialty group, taken from the catalog")
    void suggestionContent() {
        Icd10SuggestionResponse suggestion = service.search("J18", 10).get(0);

        assertThat(suggestion.icd10Code()).isEqualTo("J18");
        assertThat(suggestion.diseaseNameVi()).isEqualTo("Viêm phổi, tác nhân không xác định");
        assertThat(suggestion.diseaseNameEn()).isEqualTo("Pneumonia, organism unspecified");
        assertThat(suggestion.specialtyGroup()).isEqualTo("Nhóm");
    }

    @Test
    @DisplayName("The limit is the default when it is below 1, and never more than 20")
    void limit() {
        List<Icd10Diagnosis> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(code(String.format("Z%02d", i), "Bệnh số " + i, "Disease " + i));
        }
        when(repository.findByIsActiveTrue()).thenReturn(many);
        service = new Icd10SearchServiceImpl(repository, clock);

        assertThat(service.search("benh", 0)).hasSize(10);
        assertThat(service.search("benh", -5)).hasSize(10);
        assertThat(service.search("benh", 3)).hasSize(3);
        assertThat(service.search("benh", 20)).hasSize(20);
        assertThat(service.search("benh", 1000)).hasSize(20);
    }

    @Test
    @DisplayName("The catalog is read from the database once, not for every keystroke, and again after the refresh time")
    void catalogIsKeptAndRefreshed() {
        service.search("viem", 10);
        service.search("phoi", 10);
        service.search("tang", 10);
        verify(repository, times(1)).findByIsActiveTrue();

        clock.advance(Duration.ofMinutes(9));
        service.search("viem", 10);
        verify(repository, times(1)).findByIsActiveTrue();

        clock.advance(Duration.ofMinutes(2));
        service.search("viem", 10);
        verify(repository, times(2)).findByIsActiveTrue();
    }

    @Test
    @DisplayName("A search over a catalog ten times the size of the real one stays far under 500 ms")
    void fastEnough() {
        List<Icd10Diagnosis> big = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            big.add(code(String.format("X%04d", i), "Bệnh hô hấp loại " + i + " không xác định", "Respiratory " + i));
        }
        when(repository.findByIsActiveTrue()).thenReturn(big);
        service = new Icd10SearchServiceImpl(repository, clock);
        service.search("warm up", 10);

        long start = System.nanoTime();
        List<Icd10SuggestionResponse> found = service.search("ho hap loai 4", 10);
        long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(found).isNotEmpty();
        assertThat(millis).isLessThan(500);
    }

    @Test
    @DisplayName("The only input is the text typed: the service has no way to be given symptoms")
    void referenceToolOnly() {
        // the signature takes the typed text and a limit, nothing about the patient or the visit
        assertThat(Icd10SearchServiceImpl.class.getMethods())
                .filteredOn(method -> method.getName().equals("search"))
                .allSatisfy(method -> assertThat(method.getParameterTypes()).containsExactly(String.class, int.class));
    }
}
