/*
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.powsybl.commons.config.PlatformConfig;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.util.ServiceLoaderCache;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.reports.RaoApiReports;
import com.powsybl.tools.Version;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.CompletableFuture;

/**
 * RA optimisation main API. It is a utility class (so with only static methods) used as an entry point for running
 * a RA optimisation allowing to choose either a specific find implementation or just to rely on default one.
 *
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public final class Rao {

    private Rao() {
        throw new AssertionError("Utility class should not been instantiated");
    }

    private static final Supplier<List<RaoProvider>> RAO_PROVIDERS
        = Suppliers.memoize(() -> new ServiceLoaderCache<>(RaoProvider.class).getServices());

    /**
     * A RA optimisation runner is responsible for providing convenient methods on top of {@link RaoProvider}:
     * several variants of synchronous and asynchronous run with default parameters.
     */
    public static class Runner {

        private final RaoProvider provider;

        public Runner(RaoProvider provider) {
            this.provider = Objects.requireNonNull(provider);
        }

        /**
         * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
         */
        @Deprecated(since = "7.6.0")
        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput,
                                                     final RaoParameters parameters,
                                                     final Instant targetEndInstant,
                                                     final ReportNode reportNode) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();

            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, targetEndInstant, reportNode);
        }

        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput,
                                                     final RaoParameters parameters,
                                                     final ReportNode reportNode,
                                                     final RaoStopCondition raoStopCondition) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");
            Objects.requireNonNull(raoStopCondition, "RAO stop condition should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();

            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, reportNode, raoStopCondition);
        }

        /**
         * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
         */
        @Deprecated(since = "7.6.0")
        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final RaoParameters parameters, final Instant targetEndInstant) {
            return runAsync(raoInput, parameters, targetEndInstant, ReportNode.NO_OP);
        }

        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final RaoParameters parameters, final ReportNode reportNode) {
            return runAsync(raoInput, parameters, null, reportNode);
        }

        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final RaoParameters parameters) {
            return runAsync(raoInput, parameters, null, ReportNode.NO_OP);
        }

        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final ReportNode reportNode) {
            return runAsync(raoInput, (Instant) null, reportNode);
        }

        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput) {
            return runAsync(raoInput, (Instant) null, ReportNode.NO_OP);
        }

        /**
         * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
         */
        @Deprecated(since = "7.6.0")
        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final Instant targetEndInstant, final ReportNode reportNode) {
            return runAsync(raoInput, RaoParameters.load(reportNode), targetEndInstant, reportNode);
        }

        /**
         * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
         */
        @Deprecated(since = "7.6.0")
        public CompletableFuture<RaoResult> runAsync(final RaoInput raoInput, final Instant targetEndInstant) {
            return runAsync(raoInput, RaoParameters.load(ReportNode.NO_OP), targetEndInstant, ReportNode.NO_OP);
        }

        public CompletableFuture<RaoResult> runAsync(final TimeCoupledRaoInput raoInput,
                                                     final RaoParameters parameters,
                                                     final ReportNode reportNode) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();

            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, reportNode);
        }

        public CompletableFuture<RaoResult> runAsync(final TimeCoupledRaoInput raoInput, final ReportNode reportNode) {
            return runAsync(raoInput, RaoParameters.load(reportNode), reportNode);
        }

        public CompletableFuture<RaoResult> runAsync(final TimeCoupledRaoInput raoInput, final RaoParameters parameters) {
            return runAsync(raoInput, parameters, ReportNode.NO_OP);
        }

        public CompletableFuture<RaoResult> runAsync(final TimeCoupledRaoInput raoInput) {
            return runAsync(raoInput, ReportNode.NO_OP);
        }

        /**
         * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
         */
        @Deprecated(since = "7.6.0")
        public RaoResult run(final RaoInput raoInput,
                             final RaoParameters parameters,
                             final Instant targetEndInstant,
                             final ReportNode reportNode) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");
            Objects.requireNonNull(reportNode, "ReportNode should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();

            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, targetEndInstant, reportNode).join();
        }

        public RaoResult run(final RaoInput raoInput,
                             final RaoParameters parameters,
                             final ReportNode reportNode,
                             final RaoStopCondition raoStopCondition) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");
            Objects.requireNonNull(reportNode, "ReportNode should not be null");
            Objects.requireNonNull(raoStopCondition, "RAO stop condition should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();

            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, reportNode, raoStopCondition).join();
        }

        public RaoResult run(final RaoInput raoInput, final RaoParameters parameters, final Instant targetEndInstant) {
            return run(raoInput, parameters, targetEndInstant, ReportNode.NO_OP);
        }

        public RaoResult run(final RaoInput raoInput, final RaoParameters parameters, final ReportNode reportNode) {
            return run(raoInput, parameters, reportNode, RaoStopCondition.NO_OP);
        }

        public RaoResult run(final RaoInput raoInput, final RaoParameters parameters) {
            return run(raoInput, parameters, ReportNode.NO_OP);
        }

        public RaoResult run(final RaoInput raoInput, final RaoStopCondition raoStopCondition) {
            return run(raoInput, RaoParameters.load(ReportNode.NO_OP), ReportNode.NO_OP, raoStopCondition);
        }

        public RaoResult run(final RaoInput raoInput, final ReportNode reportNode) {
            return run(raoInput, RaoParameters.load(reportNode), reportNode, RaoStopCondition.NO_OP);
        }

        public RaoResult run(final RaoInput raoInput) {
            return run(raoInput, ReportNode.NO_OP);
        }

        public RaoResult run(TimeCoupledRaoInput raoInput, RaoParameters parameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
            Objects.requireNonNull(raoInput, "RAO input should not be null");
            Objects.requireNonNull(parameters, "parameters should not be null");

            Version openRaoVersion = ServiceLoader.load(Version.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(version -> version.getRepositoryName().equals("open-rao"))
                .findFirst().orElseThrow();
            RaoApiReports.reportRaoVersionAndGitCommit(reportNode, openRaoVersion.getMavenProjectVersion(), openRaoVersion.getGitVersion());

            return provider.run(raoInput, parameters, reportNode, raoStopCondition).join();
        }

        public RaoResult run(TimeCoupledRaoInput raoInput, ReportNode reportNode) {
            return run(raoInput, RaoParameters.load(reportNode), reportNode, RaoStopCondition.NO_OP);
        }

        public RaoResult run(TimeCoupledRaoInput raoInput, RaoParameters parameters) {
            return run(raoInput, parameters, ReportNode.NO_OP, RaoStopCondition.NO_OP);
        }

        public RaoResult run(TimeCoupledRaoInput raoInput) {
            return run(raoInput, ReportNode.NO_OP);
        }

        public String getName() {
            return provider.getName();
        }
    }

    /**
     * Get a runner for a RAO named {@code name}. In the case of a null {@code name}, default
     * implementation is used.
     *
     * @param name name of the RAO implementation, null if we want to use default one
     * @return a runner for RAO implementation named {@code name}
     */
    public static Runner find(String name) {
        return find(name, RAO_PROVIDERS.get(), PlatformConfig.defaultConfig());
    }

    /**
     * Get a runner for default RAO implementation.
     *
     * @return a runner for default RAO implementation
     * @throws OpenRaoException in case we cannot find a default implementation
     */
    public static Runner find() {
        return find("OpenRAO");
    }

    /**
     * A variant of {@link Rao#find(String)} intended to be used for unit testing that allow passing
     * an explicit provider list instead of relying on service loader and an explicit {@link PlatformConfig}
     * instead of global one.
     *
     * @param name           name of the RAO implementation, null if we want to use default one
     * @param providers      flowbased provider list
     * @param platformConfig platform config to look for default flowbased implementation name
     * @return a runner for flowbased implementation named {@code name}
     */
    public static Runner find(String name, List<RaoProvider> providers, PlatformConfig platformConfig) {
        Objects.requireNonNull(providers);
        Objects.requireNonNull(platformConfig);

        if (providers.isEmpty()) {
            throw new OpenRaoException("No RAO providers found");
        }

        // if no RAO implementation name is provided through the API we look for information
        // in platform configuration
        String raOptimizerName = name != null ? name : platformConfig.getOptionalModuleConfig("rao")
            .flatMap(mc -> mc.getOptionalStringProperty("default"))
            .orElse(null);
        RaoProvider provider;
        if (providers.size() == 1 && raOptimizerName == null) {
            // no information to select the implementation but only one provider, so we can use it by default
            // (that is the most common use case)
            provider = providers.getFirst();
        } else {
            if (providers.size() > 1 && raOptimizerName == null) {
                // several providers and no information to select which one to choose, we can only throw
                // an exception
                List<String> raOptimizerNames = providers.stream().map(RaoProvider::getName).toList();
                throw new OpenRaoException("Several RAO implementations found (" + raOptimizerNames
                    + "), you must add configuration to select the implementation");
            }
            provider = providers.stream()
                .filter(p -> p.getName().equals(raOptimizerName))
                .findFirst()
                .orElseThrow(() -> new OpenRaoException("RA optimizer provider '" + raOptimizerName + "' not found"));
        }

        return new Runner(provider);
    }

    /**
     * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
     */
    @Deprecated(since = "7.6.0")
    public static CompletableFuture<RaoResult> runAsync(RaoInput raoInput, RaoParameters parameters, Instant targetEndInstant) {
        return find().runAsync(raoInput, parameters, targetEndInstant);
    }

    /**
     * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
     */
    @Deprecated(since = "7.6.0")
    public static CompletableFuture<RaoResult> runAsync(RaoInput raoInput, Instant targetEndInstant) {
        return find().runAsync(raoInput, targetEndInstant);
    }

    /**
     * @deprecated since 7.6.0, use {@link TargetEndInstantRaoStopCondition} instead of {@code targetEndInstant}.
     */
    @Deprecated(since = "7.6.0")
    public static RaoResult run(RaoInput raoInput, RaoParameters parameters, Instant targetEndInstant) {
        return find().run(raoInput, parameters, targetEndInstant);
    }

    public static RaoResult run(RaoInput raoInput, RaoParameters parameters) {
        return find().run(raoInput, parameters);
    }

    public static RaoResult run(RaoInput raoInput) {
        return find().run(raoInput);
    }

    public static RaoResult run(TimeCoupledRaoInput raoInput, RaoParameters parameters, final ReportNode reportNode, final RaoStopCondition raoStopCondition) {
        return find().run(raoInput, parameters, reportNode, raoStopCondition);
    }

    public static RaoResult run(TimeCoupledRaoInput raoInput, final ReportNode reportNode) {
        return find().run(raoInput, reportNode);
    }

    public static CompletableFuture<RaoResult> runAsync(TimeCoupledRaoInput raoInput, RaoParameters parameters, final ReportNode reportNode) {
        return find().runAsync(raoInput, parameters, reportNode);
    }

    public static CompletableFuture<RaoResult> runAsync(TimeCoupledRaoInput raoInput, final ReportNode reportNode) {
        return find().runAsync(raoInput, reportNode);
    }
}
