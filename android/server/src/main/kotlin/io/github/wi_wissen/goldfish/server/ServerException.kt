// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.Problem
import java.io.IOException

public enum class ServerProblem {
    /** No answer: no network, wrong address, server off. */
    UNREACHABLE,

    /** No school server was announced in the network (or not the one of server.json). */
    NOT_FOUND,

    /** Somebody else answers: not the certificate this tablet was paired with. */
    WRONG_CERTIFICATE,

    /** The server does not hold the school's pairing key, or has none. */
    WRONG_KEY,

    /** Two school servers hold the key: switch the role off on one of them. */
    TWO_SERVERS,

    /** Wrong main password of the server. */
    WRONG_PASSWORD,

    /** Too many failed attempts: the server refuses for some minutes. */
    TOO_MANY_ATTEMPTS,

    /** The server no longer knows this tablet: pair it again. */
    NOT_PAIRED,

    /** The session is over: midnight, a password reset, or signed out. */
    SIGNED_OUT,

    /** Not allowed for this person. */
    DENIED,

    /** This device has no school server role. */
    NO_SERVER,

    /** Another device had the name of this tablet lately: no certificate for the classroom. */
    NAME_TAKEN,

    /** The server cannot sign: it has no school key it can use. */
    NO_SCHOOL_KEY,

    /** The settings of the server are not valid, see [ServerException.problems]. */
    BAD_SETTINGS,

    /** An answer that does not fit the protocol. */
    BAD_ANSWER,
}

/** The only exception of this module. The message holds no password, token or key. */
public class ServerException(
    public val problem: ServerProblem,
    detail: String = "",
    cause: Throwable? = null,
    public val problems: List<Problem> = emptyList(),
) : IOException(if (detail.isEmpty()) problem.name else "${problem.name}: $detail", cause)
