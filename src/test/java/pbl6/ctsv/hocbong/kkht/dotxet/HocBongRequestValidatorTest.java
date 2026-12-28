package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.mapper.DotXetMapper;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

/** HB-T00-013/016/023/033/034/038/059/060; pure contract rules, no SQL. */
class HocBongRequestValidatorTest {
    @Test void listDefaultsRespectResourceLimitsAndOffset(){
        assertThat(HocBongRequestValidator.roundPage(null,null)).containsExactly(0,10);
        assertThat(HocBongRequestValidator.roundPage("1","100")).containsExactly(1,100);
        assertThat(HocBongRequestValidator.sponsoredPage(null,null)).containsExactly(0,20);
        assertThat(HocBongRequestValidator.sponsoredPage("2000","50")).containsExactly(2000,50);
        assertThatThrownBy(()->HocBongRequestValidator.sponsoredPage("0","51")).isInstanceOf(HocBongFailure.class);
        assertThatThrownBy(()->HocBongRequestValidator.sponsoredPage("2001","50")).isInstanceOf(HocBongFailure.class);
    }

    private final ObjectMapper json = new ObjectMapper();

    @Test void derivesYearAndSemesterFromCodeNotSourcePkOrGlobalOrder() {
        assertThat(MaHocKyValidator.period("2510")).contains(new MaHocKyValidator.Period("2025-2026", 1, false));
        assertThat(MaHocKyValidator.period("2520")).contains(new MaHocKyValidator.Period("2025-2026", 2, false));
        assertThat(MaHocKyValidator.period("2521")).contains(new MaHocKyValidator.Period("2025-2026", 2, true));
        assertThat(MaHocKyValidator.period("9910")).contains(new MaHocKyValidator.Period("2099-2100", 1, false));
    }

    @ParameterizedTest @ValueSource(strings={"", "21", "251A", "25100", "2530", " 2510", "2510 "})
    void unsupportedCodesDoNotGuessAMapping(String code) {
        assertThat(MaHocKyValidator.period(code)).isEmpty();
    }

    @Test void absentCodeCannotBeMapped() { assertThat(MaHocKyValidator.period(null)).isEmpty(); }

    @Test void acceptsTheFullPositiveBigintRangeAsStrings() {
        assertThat(HocBongRequestValidator.id("id", "1")).isEqualTo(1);
        assertThat(HocBongRequestValidator.id("id", "9223372036854775807")).isEqualTo(Long.MAX_VALUE);
    }

    @ParameterizedTest @ValueSource(strings={"", "0", "01", "-1", "+1", " 1", "1.0", "9223372036854775808"})
    void rejectsNonCanonicalIds(String id) { invalid(() -> HocBongRequestValidator.id("id", id), "id"); }

    @Test void enforcesPageBoundsWithoutIntegerOverflow() {
        assertThat(HocBongRequestValidator.page(null,null)).containsExactly(0,20);
        assertThat(HocBongRequestValidator.page("1000","100")).containsExactly(1000,100);
        invalid(() -> HocBongRequestValidator.page("1001","100"),"page");
        invalid(() -> HocBongRequestValidator.page("01","20"),"page");
        invalid(() -> HocBongRequestValidator.page("2147483647","100"),"page");
        invalid(() -> HocBongRequestValidator.page("0","0"),"size");
        invalid(() -> HocBongRequestValidator.page("0","101"),"size");
    }

    @Test void keepsPreconditionFailuresDistinctAndBindsTagToRootAndRepresentation() {
        String first=DotXetMapper.tag(1,new byte[]{1,2},"before",json);
        assertThat(first).matches("\"[A-Za-z0-9_-]+\"");
        assertThat(DotXetMapper.tag(2,new byte[]{1,2},"before",json)).isNotEqualTo(first);
        assertThat(DotXetMapper.tag(1,new byte[]{1,2},"after",json)).isNotEqualTo(first);
        assertThatThrownBy(() -> HocBongEtagGuard.match(first,null)).isInstanceOfSatisfying(HocBongFailure.class,e -> assertThat(e.status()).isEqualTo(428));
        invalid(() -> HocBongEtagGuard.match(first,"W/"+first),"If-Match");
        assertThatThrownBy(() -> HocBongEtagGuard.match(first,"\"stale\"")).isInstanceOfSatisfying(HocBongFailure.class,e -> assertThat(e.status()).isEqualTo(412));
        assertThatCode(() -> HocBongEtagGuard.match(first,first)).doesNotThrowAnyException();
    }

    @Test void trimsSearchWithoutChangingLiteralWildcards() {
        assertThat(HocBongRequestValidator.queryText("  %[đợt]_  ")).isEqualTo("%[đợt]_");
        assertThat(HocBongRequestValidator.queryText(" ")).isNull();
        invalid(() -> HocBongRequestValidator.queryText("a".repeat(129)),"q");
    }

    @Test void queryLimitCountsUnicodeCharactersWhileNamesKeepTheirUtf16Limit() {
        String boundary="😀".repeat(128);
        assertThat(HocBongRequestValidator.queryText(boundary)).isEqualTo(boundary);
        invalid(() -> HocBongRequestValidator.queryText(boundary+"😀"),"q");
    }

    private void invalid(Throwing action,String field) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(HocBongFailure.class,e -> {
            assertThat(e.status()).isEqualTo(400); assertThat(e.code()).isEqualTo("VALIDATION_ERROR"); assertThat(e.field()).isEqualTo(field);
        });
    }
    private interface Throwing { void run() throws Exception; }
}
