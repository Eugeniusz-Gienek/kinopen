/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.eugeniusz_gienek.kinopen;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Threads for a list that's being scrolled: what was asked for last is on the screen now, so it goes first */
final class Later {
    private Later() { }

    static ExecutorService pool(String name, int threads) {
        LinkedBlockingDeque<Runnable> waiting = new LinkedBlockingDeque<Runnable>() {
            @Override
            public boolean offer(Runnable r) {
                return offerFirst(r);
            }
        };
        ThreadPoolExecutor p = new ThreadPoolExecutor(threads, threads, 5, TimeUnit.SECONDS, waiting, r -> {
            Thread t = new Thread(r, name);
            t.setPriority(Thread.MIN_PRIORITY + 2);
            return t;
        });
        p.allowCoreThreadTimeOut(true);
        return p;
    }
}
