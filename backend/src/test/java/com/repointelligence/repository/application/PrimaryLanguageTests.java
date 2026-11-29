package com.repointelligence.repository.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrimaryLanguageTests {

	private record Lang(String name, BigDecimal share) {
	}

	private static Lang lang(String name, String share) {
		return new Lang(name, share == null ? null : new BigDecimal(share));
	}

	private static String primary(List<Lang> languages) {
		return PrimaryLanguage.choose(languages, Lang::name, Lang::share).map(Lang::name).orElse(null);
	}

	@Test
	void skipsStylesheetsAndMarkupEvenWhenTheyHaveTheLargestShare() {
		// spring-petclinic as measured: CSS 54.4%, Java 27.5%
		assertThat(primary(List.of(lang("CSS", "54.4"), lang("Java", "27.5"), lang("HTML", "6.0")))).isEqualTo("Java");
	}

	@Test
	void skipsDataFormats() {
		assertThat(primary(List.of(lang("JSON", "60.0"), lang("YAML", "10.0"), lang("TypeScript", "30.0"))))
			.isEqualTo("TypeScript");
	}

	@Test
	void picksTheLargestProgrammingLanguage() {
		assertThat(primary(List.of(lang("Python", "40.0"), lang("Shell", "5.0"), lang("CSS", "55.0")))).isEqualTo("Python");
	}

	@Test
	void aLanguageWithoutAShareCountsAsZero() {
		assertThat(primary(List.of(lang("Java", null), lang("Shell", "0.5")))).isEqualTo("Shell");
		assertThat(primary(List.of(lang("Java", null), lang("CSS", "90.0")))).isEqualTo("Java");
	}

	@Test
	void fallsBackToTheLargestNonProgrammingLanguageWhenNothingElseExists() {
		assertThat(primary(List.of(lang("Markdown", "30.0"), lang("CSS", "70.0")))).isEqualTo("CSS");
	}

	@Test
	void tiesBreakAlphabeticallyAndAnEmptyListHasNoPrimary() {
		assertThat(primary(List.of(lang("Go", "50.0"), lang("C", "50.0")))).isEqualTo("C");
		assertThat(primary(List.of())).isNull();
	}

	private static BigDecimal programmingShare(List<Lang> languages, String chosen) {
		Lang lang = languages.stream().filter(l -> l.name().equals(chosen)).findFirst().orElseThrow();
		return PrimaryLanguage.programmingShare(languages, lang, Lang::name, Lang::share);
	}

	@Test
	void theShareIsRebasedToProgrammingLanguagesOnly() {
		// spring-petclinic as measured: CSS 54.4, Java 27.5, the rest 18.1 (HTML 6.0 and SQL 12.1 here)
		List<Lang> petclinic = List.of(lang("CSS", "54.4"), lang("Java", "27.5"), lang("HTML", "6.0"),
				lang("SQL", "12.1"));
		// 27.5 / (27.5 + 12.1) = 69.4%
		assertThat(programmingShare(petclinic, "Java")).isEqualByComparingTo("69.4");
	}

	@Test
	void aSoleProgrammingLanguageReadsOneHundredPercent() {
		assertThat(programmingShare(List.of(lang("Java", "27.5"), lang("CSS", "72.5")), "Java"))
			.isEqualByComparingTo("100.0");
	}

	@Test
	void theShareIsUnchangedForANonProgrammingChoiceOrAMissingShare() {
		List<Lang> docsOnly = List.of(lang("CSS", "70.0"), lang("Markdown", "30.0"));
		assertThat(programmingShare(docsOnly, "CSS")).isEqualByComparingTo("70.0");
		assertThat(programmingShare(List.of(lang("Java", null), lang("CSS", "90.0")), "Java")).isNull();
	}

}
