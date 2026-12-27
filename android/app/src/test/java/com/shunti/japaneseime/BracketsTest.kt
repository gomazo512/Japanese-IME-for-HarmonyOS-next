package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BracketsTest {
@Test
fun pairTapCandidatesStartWithTappedPairAndIncludeHalfAndOtherPairs() {
val cands = Brackets.candidatesFor("（）")
assertEquals("（）", cands.first())
assertTrue("()" in cands)
assertTrue("「」" in cands)
assertTrue("\u3010\u3011" in cands)
assertTrue("[]" in cands)
assertEquals(Brackets.ALL.size, cands.size)
assertEquals(cands.size, cands.distinct().size)
}

@Test
fun otherBracketPairTapsAlsoLeadWithTappedPair() {
assertEquals("「」", Brackets.candidatesFor("「」").first())
assertEquals("\u3010\u3011", Brackets.candidatesFor("\u3010\u3011").first())
assertTrue("（）" in Brackets.candidatesFor("「」"))
assertTrue("()" in Brackets.candidatesFor("\u3010\u3011"))
}

@Test
fun suffixPairKeepsPrefixAndOffersPairVariants() {
val cands = Brackets.candidatesFor("あした（）")
assertEquals("あした（）", cands.first())
assertTrue("あした()" in cands)
assertTrue("あした「」" in cands)
assertTrue("あした\u3010\u3011" in cands)
}

@Test
fun singleBracketAndKakkoReadingKeepExistingVariants() {
assertEquals("（", Brackets.variants("（").first())
assertTrue("(" in Brackets.variants("（"))
assertEquals("）", Brackets.variants("）").first())
assertTrue(")" in Brackets.variants("）"))
assertTrue("（）" in Brackets.variants("かっこ"))
assertTrue("()" in Brackets.variants("かっこ"))
}

@Test
fun trailingPairDetectionForCaretInsidePair() {
assertEquals("（）", Brackets.trailingPair("（）"))
assertEquals("()", Brackets.trailingPair("あした()"))
assertEquals("「」", Brackets.trailingPair("あした「」"))
// 単体では組にしない括弧も、組で確定したときは中心へ入れる
assertEquals("<>", Brackets.trailingPair("<>"))
assertEquals("＜＞", Brackets.trailingPair("＜＞"))
assertNull(Brackets.trailingPair("（あ）"))
assertNull(Brackets.trailingPair("あした"))
assertNull(Brackets.trailingPair("（"))
assertTrue(Brackets.isPair("\u3010\u3011"))
assertFalse(Brackets.isPair("【"))
}
}
