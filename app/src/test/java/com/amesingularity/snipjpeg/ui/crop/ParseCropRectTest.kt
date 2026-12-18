package com.amesingularity.snipjpeg.ui.crop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParseCropRectTest {

    @Test
    fun parsesFourIntegers() {
        assertArrayEquals(intArrayOf(10, 20, 30, 40), parseRectCoords("10,20,30,40"))
    }

    @Test
    fun acceptsNegativeValues() {
        assertArrayEquals(intArrayOf(-10, -20, 30, 40), parseRectCoords("-10,-20,30,40"))
    }

    @Test
    fun rejectsNullAndEmpty() {
        assertNull(parseRectCoords(null))
        assertNull(parseRectCoords(""))
    }

    @Test
    fun rejectsWrongElementCount() {
        assertNull(parseRectCoords("1,2,3"))
        assertNull(parseRectCoords("1,2,3,4,5"))
    }

    @Test
    fun rejectsNonNumeric() {
        assertNull(parseRectCoords("a,2,3,4"))
        assertNull(parseRectCoords("1,2.5,3,4"))
    }

    @Test
    fun rejectsWhitespaceAndEmptyToken() {
        assertNull(parseRectCoords(" 1,2,3,4"))
        assertNull(parseRectCoords("1,2,3,4 "))
        assertNull(parseRectCoords("1,,3,4"))
    }

    @Test
    fun rejectsOverflow() {
        assertNull(parseRectCoords("2147483648,0,0,0"))
        assertNull(parseRectCoords("-2147483649,0,0,0"))
    }
}
