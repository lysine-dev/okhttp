/*
 * Copyright (c) 2026 OkHttp Authors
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
package okhttp3

/**
 * Returns an [Interceptor] that serves requests from, and writes responses to,
 * [Interceptor.Chain.cache].
 *
 * **IMPORTANT**: you do **NOT** usually need to use this function to benefit from OkHttp caching,
 * as [OkHttpClient] internally calls this interceptor by default after application interceptors
 * if caching is enabled. This function is only useful in narrow, advanced cases, e.g. alongside a
 * short-circuiting application interceptor. This will not apply to most users.
 */
fun cacheInterceptor(): Interceptor = okhttp3.internal.cache.CacheInterceptor()
