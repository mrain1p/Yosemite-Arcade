package com.yosemite.arcade;

/** Review L6: a certificate refused, an address not found and a timeout no longer all read the same. */
public final class ANoAnswerSaysWhyWhenItKnows {
    public static void testEachKindHasItsSentence() {
        T.yes(Reach.cause("SSLHandshakeException").contains("certificate"), "certificate");
        T.yes(Reach.cause("CertificateException").contains("certificate"), "certificate, by its cause");
        T.yes(Reach.cause("UnknownHostException").contains("couldn't be found"), "name");
        T.yes(Reach.cause("SocketTimeoutException").contains("too long"), "timeout");
        T.eq(null, Reach.cause("IOException"), "nothing more to say");
        T.eq(null, Reach.cause(null), "none");
    }
}
