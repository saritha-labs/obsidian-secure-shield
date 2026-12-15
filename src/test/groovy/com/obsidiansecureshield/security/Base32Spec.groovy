package com.obsidiansecureshield.security

import spock.lang.Specification

class Base32Spec extends Specification {

    def "encode and decode round trip"() {
        given:
        byte[] data = "hello".getBytes("UTF-8")
        when:
        def enc = Base32.encode(data)
        def dec = Base32.decode(enc)
        then:
        new String(dec, "UTF-8") == "hello"
    }

    def "decode invalid char throws"() {
        when:
        Base32.decode("!!!")
        then:
        thrown(IllegalArgumentException)
    }

    def "decode strips padding"() {
        given:
        byte[] data = "a".getBytes("UTF-8")
        when:
        def enc = Base32.encode(data)
        def dec = Base32.decode(enc + "====")
        then:
        new String(dec, "UTF-8") == "a"
    }

    def "encode empty"() {
        expect:
        Base32.encode(new byte[0]) == ""
    }
}
