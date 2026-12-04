package com.hpms.service.prescription.impl;

import com.hpms.dto.response.prescription.MedicationSuggestionResponse;
import com.hpms.entity.prescription.Medication;
import com.hpms.exception.AppException;
import com.hpms.repository.prescription.MedicationRepository;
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
class MedicationSearchServiceImplTest {

    @Mock private MedicationRepository repository;

    private MutableClock clock;
    private MedicationSearchServiceImpl service;

    private static Medication medication(String code, String name, String ingredient) {
        return Medication.builder().medicationId(code).medicationCode(code).commercialName(name)
                .activeIngredient(ingredient).dosageStrength("500").unitOfMeasure("mg").administrationRoute("Uống")
                .dosageForm("Viên nén").build();
    }

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-28T03:00:00Z"));
        when(repository.findByIsActiveTrue()).thenReturn(List.of(
                medication("TH-0001", "Amlodipine 5mg", "Amlodipine"),
                medication("TH-0007", "Panadol 500mg", "Paracetamol"),
                medication("TH-0008", "Hapacol 650", "Paracetamol"),
                medication("TH-0010", "Augmentin 625mg", "Amoxicillin + Clavulanic acid"),
                medication("TH-0011", "Amoxicillin 500mg", "Amoxicillin"),
                medication("TH-0020", "Nexium 40mg", "Esomeprazol")));
        service = new MedicationSearchServiceImpl(repository, clock);
    }

    private List<String> codesFor(String query) {
        return service.search(query, 10).stream().map(MedicationSuggestionResponse::medicationId).toList();
    }

    @Test
    @DisplayName("A medication is found by its brand name, in any case")
    void findsByBrandName() {
        assertThat(codesFor("Panadol")).containsExactly("TH-0007");
        assertThat(codesFor("PANADOL")).containsExactly("TH-0007");
        assertThat(codesFor("hapa")).containsExactly("TH-0008");
    }

    @Test
    @DisplayName("A medication is found by its active ingredient, whatever the brand")
    void findsByActiveIngredient() {
        assertThat(codesFor("paracetamol")).containsExactly("TH-0008", "TH-0007");
        assertThat(codesFor("esomeprazol")).containsExactly("TH-0020");
    }

    @Test
    @DisplayName("A medication is found by its code, an exact code first")
    void findsByCode() {
        assertThat(codesFor("TH-0007")).containsExactly("TH-0007");
        assertThat(codesFor("th-001")).containsExactly("TH-0011", "TH-0010");
    }

    @Test
    @DisplayName("Better matches come first: a name that starts with the text, then an ingredient, then a word, then inside")
    void ranking() {
        when(repository.findByIsActiveTrue()).thenReturn(List.of(
                medication("Z5", "Zzz", "Has ab inside"),
                medication("Z4", "Cóab dính liền", "Zzz"),
                medication("Z3", "Có ab ở giữa", "Zzz"),
                medication("Z2", "Zzz", "Abxyz"),
                medication("Z1", "Abc đầu tên", "Zzz"),
                medication("AB", "Zzz", "Zzz")));
        service = new MedicationSearchServiceImpl(repository, clock);

        assertThat(codesFor("ab")).containsExactly("AB", "Z1", "Z2", "Z3", "Z5", "Z4");
    }

    @Test
    @DisplayName("Tone marks do not matter in the text or in the name")
    void toneMarks() {
        when(repository.findByIsActiveTrue()).thenReturn(List.of(
                medication("TH-1", "Viên sủi Efferalgan", "Paracetamol")));
        service = new MedicationSearchServiceImpl(repository, clock);

        assertThat(codesFor("vien sui")).containsExactly("TH-1");
        assertThat(codesFor("Viên sủi")).containsExactly("TH-1");
    }

    @Test
    @DisplayName("Fewer than two letters or digits is refused with SYS_006, and nothing matching is an empty list")
    void tooShortAndNoMatch() {
        for (String query : new String[] {"", " ", "a", "--", "- -"}) {
            assertThatThrownBy(() -> service.search(query, 10))
                    .as("query '%s'", query)
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));
        }
        assertThatThrownBy(() -> service.search(null, 10)).isInstanceOf(AppException.class);
        assertThat(service.search("khongcoma", 10)).isEmpty();
    }

    @Test
    @DisplayName("A suggestion carries what the screen shows and what the line needs, taken from the formulary")
    void suggestionContent() {
        MedicationSuggestionResponse suggestion = service.search("Panadol", 10).get(0);

        assertThat(suggestion.medicationId()).isEqualTo("TH-0007");
        assertThat(suggestion.medicationCode()).isEqualTo("TH-0007");
        assertThat(suggestion.commercialName()).isEqualTo("Panadol 500mg");
        assertThat(suggestion.activeIngredient()).isEqualTo("Paracetamol");
        assertThat(suggestion.dosageForm()).isEqualTo("Viên nén");
        assertThat(suggestion.dosageStrength()).isEqualTo("500");
        assertThat(suggestion.unitOfMeasure()).isEqualTo("mg");
        assertThat(suggestion.administrationRoute()).isEqualTo("Uống");
    }

    @Test
    @DisplayName("The limit is the default below 1 and never more than 20")
    void limit() {
        List<Medication> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(medication(String.format("TH-%04d", i), "Thuốc số " + i, "Hoạt chất " + i));
        }
        when(repository.findByIsActiveTrue()).thenReturn(many);
        service = new MedicationSearchServiceImpl(repository, clock);

        assertThat(service.search("thuoc", 0)).hasSize(10);
        assertThat(service.search("thuoc", 3)).hasSize(3);
        assertThat(service.search("thuoc", 1000)).hasSize(20);
    }

    @Test
    @DisplayName("The formulary is read once, not for every keystroke, and again after the refresh time")
    void catalogIsKeptAndRefreshed() {
        service.search("pana", 10);
        service.search("amlo", 10);
        verify(repository, times(1)).findByIsActiveTrue();

        clock.advance(Duration.ofMinutes(11));
        service.search("pana", 10);
        verify(repository, times(2)).findByIsActiveTrue();
    }

    @Test
    @DisplayName("A search over a formulary far larger than a real one stays far under 500 ms")
    void fastEnough() {
        List<Medication> big = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            big.add(medication(String.format("TH-%04d", i), "Thuốc hạ sốt loại " + i, "Hoạt chất " + i));
        }
        when(repository.findByIsActiveTrue()).thenReturn(big);
        service = new MedicationSearchServiceImpl(repository, clock);
        service.search("warm up", 10);

        long start = System.nanoTime();
        List<MedicationSuggestionResponse> found = service.search("ha sot loai 4", 10);
        long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(found).isNotEmpty();
        assertThat(millis).isLessThan(500);
    }
}
