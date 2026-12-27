// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import java.net.InetAddress
import javax.net.SocketFactory

/** How the school is reached: a tablet with several networks has to take the right one, also for the names. */
public class Connections(
    internal val sockets: SocketFactory = SocketFactory.getDefault(),
    internal val lookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
)
