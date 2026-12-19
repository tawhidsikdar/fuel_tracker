package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test

class OdometerEstimatorTest {
    private val zone = ZoneId.of("Asia/Dhaka") // UTC+6, no DST
    private var nextId = 1L

    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Instant =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant()

    private fun reading(t: Instant, km: Double) = OdometerReading(t, km)

    private fun fill(time: LocalDateTime, odo: Double, full: Boolean = true) = FillUp(
        id = nextId++, vehicleId = 1, time = time, odometerKm = odo, litres = 5.0, pricePerLitre = 1.0,
        totalCost = 5.0, isFull = full, missedPrevious = false, station = null, note = null,
    )

    private fun cost(date: LocalDate, odo: Double?) = Cost(
        id = nextId++, vehicleId = 1, date = date, categoryId = 1, title = null, amount = 1.0,
        odometerKm = odo, note = null, repeatEveryMonths = null, repeatOriginId = null,
    )

    private fun ride(start: Instant, end: Instant, km: Double, counted: Boolean = true) = Ride(
        id = nextId++, vehicleId = 1, start = start, end = end, km = km, auto = true, counted = counted,
    )

    private fun period(start: Instant, end: Instant?) = TrackingPeriod(start, end)

    // ---- readings ----

    @Test fun readingsUseZoneAndNoonForCostsAndSkipNullOdometer() {
        val f = fill(LocalDateTime.of(2026, 3, 10, 9, 0), 1000.0)
        val c1 = cost(LocalDate.of(2026, 3, 5), 900.0)
        val c2 = cost(LocalDate.of(2026, 3, 6), null)
        val r = OdometerEstimator.readings(listOf(f), listOf(c1, c2), zone)
        assertThat(r).containsExactly(
            reading(at(2026, 3, 5, 12), 900.0),
            reading(at(2026, 3, 10, 9), 1000.0),
        ).inOrder()
    }

    @Test fun readingsSortedByTimeThenKm() {
        val a = fill(LocalDateTime.of(2026, 3, 10, 9, 0), 1200.0)
        val b = fill(LocalDateTime.of(2026, 3, 10, 9, 0), 1100.0)
        val c = fill(LocalDateTime.of(2026, 3, 1, 9, 0), 5000.0)
        val r = OdometerEstimator.readings(listOf(a, b, c), emptyList(), zone)
        assertThat(r.map { it.km }).containsExactly(5000.0, 1100.0, 1200.0).inOrder()
    }

    @Test fun backdatedReadingDoesNotBecomeBaseline() {
        // Entered last (highest id) but dated earlier: must not be the baseline.
        val latest = fill(LocalDateTime.of(2026, 3, 10, 9, 0), 2000.0)
        val backdated = fill(LocalDateTime.of(2026, 2, 1, 9, 0), 1500.0)
        val r = OdometerEstimator.readings(listOf(latest, backdated), emptyList(), zone)
        val e = OdometerEstimator.estimate(r, emptyList(), emptyList(), at(2026, 3, 10, 18), zone)!!
        assertThat(e.baselineKm).isEqualTo(2000.0)
    }

    // ---- avgDailyKm ----

    @Test fun avgDailyKmOverSpan() {
        val r = listOf(reading(at(2026, 3, 1, 12), 1000.0), reading(at(2026, 3, 11, 12), 1200.0))
        assertThat(OdometerEstimator.avgDailyKm(r, at(2026, 3, 12))).isEqualTo(20.0)
    }

    @Test fun avgDailyKmIgnoresReadingsOlderThan90Days() {
        val now = at(2026, 6, 1, 12)
        val r = listOf(
            reading(at(2025, 1, 1, 12), 0.0),
            reading(at(2026, 5, 1, 12), 1000.0),
            reading(at(2026, 5, 11, 12), 1100.0),
        )
        assertThat(OdometerEstimator.avgDailyKm(r, now)).isEqualTo(10.0)
    }

    @Test fun avgDailyKmNullWithFewerThanTwoRecentReadings() {
        val now = at(2026, 6, 1, 12)
        assertThat(OdometerEstimator.avgDailyKm(emptyList(), now)).isNull()
        assertThat(OdometerEstimator.avgDailyKm(listOf(reading(at(2026, 5, 1), 1.0)), now)).isNull()
        val r = listOf(reading(at(2025, 1, 1), 0.0), reading(at(2026, 5, 1), 1000.0))
        assertThat(OdometerEstimator.avgDailyKm(r, now)).isNull()
    }

    @Test fun avgDailyKmNullWhenSpanUnderOneDay() {
        val r = listOf(reading(at(2026, 3, 1, 8), 1000.0), reading(at(2026, 3, 1, 20), 1100.0))
        assertThat(OdometerEstimator.avgDailyKm(r, at(2026, 3, 2))).isNull()
    }

    @Test fun avgDailyKmSpanIsFractional() {
        val r = listOf(reading(at(2026, 3, 1, 0), 1000.0), reading(at(2026, 3, 2, 12), 1150.0))
        assertThat(OdometerEstimator.avgDailyKm(r, at(2026, 3, 3))).isEqualTo(100.0)
    }

    // ---- calibration ----

    @Test fun calibrationClampsHigh() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 2, 28), at(2026, 3, 11)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.15)
    }

    @Test fun calibrationClampsLow() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 1100.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 400.0))
        val p = listOf(period(at(2026, 2, 28), at(2026, 3, 11)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(0.85)
    }

    @Test fun calibrationUnclampedRatio() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 1105.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 100.0))
        val p = listOf(period(at(2026, 2, 28), at(2026, 3, 11)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isWithin(1e-9).of(1.05)
    }

    @Test fun calibrationDefaultsToOneWithoutQualifyingGap() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        assertThat(OdometerEstimator.calibration(r, emptyList(), emptyList())).isEqualTo(1.0)
        // covered but no rides
        val p = listOf(period(at(2026, 2, 28), at(2026, 3, 11)))
        assertThat(OdometerEstimator.calibration(r, emptyList(), p)).isEqualTo(1.0)
    }

    @Test fun calibrationRequiresFullCoverage() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val partial = listOf(period(at(2026, 3, 1), at(2026, 3, 9)))
        assertThat(OdometerEstimator.calibration(r, rides, partial)).isEqualTo(1.0)
    }

    @Test fun calibrationCoverageMayBeUnionOfPeriods() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 3, 1), at(2026, 3, 5)), period(at(2026, 3, 4), at(2026, 3, 10)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.15)
    }

    @Test fun calibrationHoleBetweenPeriodsDoesNotQualify() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 3, 1), at(2026, 3, 4)), period(at(2026, 3, 6), at(2026, 3, 10)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.0)
    }

    @Test fun calibrationPeriodStartingAfterGapStartDoesNotQualify() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 3, 1, 1), at(2026, 3, 11)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.0)
    }

    @Test fun calibrationTouchingPeriodsQualify() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 3, 1), at(2026, 3, 5)), period(at(2026, 3, 5), at(2026, 3, 10)))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.15)
    }

    @Test fun calibrationOpenEndedPeriodCoversToGapEnd() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 2000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 800.0))
        val p = listOf(period(at(2026, 2, 1), null))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.15)
    }

    @Test fun calibrationIgnoresUncountedRidesAndRidesOutsideGap() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 1105.0))
        val rides = listOf(
            ride(at(2026, 3, 2), at(2026, 3, 2, 1), 100.0),
            ride(at(2026, 3, 3), at(2026, 3, 3, 1), 500.0, counted = false),
            ride(at(2026, 3, 10, 0, 30), at(2026, 3, 10, 1), 500.0), // after b
            ride(at(2026, 2, 28), at(2026, 2, 28, 23), 500.0), // before a
        )
        val p = listOf(period(at(2026, 2, 1), null))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isWithin(1e-9).of(1.05)
    }

    @Test fun calibrationProRatesRidesStraddlingGapEdges() {
        // Gap Mar 1 00:00 .. Mar 10 00:00, 121 km on the odometer.
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 1121.0))
        val rides = listOf(
            ride(at(2026, 3, 2), at(2026, 3, 2, 1), 80.0),
            ride(at(2026, 3, 9, 23), at(2026, 3, 10, 1), 40.0), // half inside: 20
            ride(at(2026, 2, 28, 23), at(2026, 3, 1, 1), 20.0), // half inside: 10
        )
        val p = listOf(period(at(2026, 2, 1), null))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isWithin(1e-9).of(1.1)
    }

    @Test fun calibrationSkipsNonPositiveActual() {
        val r = listOf(reading(at(2026, 3, 1), 1000.0), reading(at(2026, 3, 10), 1000.0))
        val rides = listOf(ride(at(2026, 3, 2), at(2026, 3, 2, 1), 100.0))
        val p = listOf(period(at(2026, 2, 1), null))
        assertThat(OdometerEstimator.calibration(r, rides, p)).isEqualTo(1.0)
    }

    @Test fun calibrationUsesOnlyLastFiveGaps() {
        // 6 gaps: first has ratio 1.15 (clamp irrelevant; sums), last five have ratio 0.9.
        val readings = mutableListOf(reading(at(2026, 1, 1), 0.0))
        val rides = mutableListOf<Ride>()
        var km = 0.0
        for (i in 0 until 6) {
            val actual = if (i == 0) 115.0 else 90.0
            km += actual
            readings += reading(at(2026, 1, 1).plusSeconds((i + 1) * 86_400L), km)
            rides += ride(at(2026, 1, 1).plusSeconds(i * 86_400L + 60), at(2026, 1, 1).plusSeconds(i * 86_400L + 120), 100.0)
        }
        val p = listOf(period(at(2025, 12, 1), null))
        assertThat(OdometerEstimator.calibration(readings, rides, p)).isWithin(1e-9).of(0.9)
    }

    // ---- estimate ----

    @Test fun estimateNullWithoutReadings() {
        assertThat(OdometerEstimator.estimate(emptyList(), emptyList(), emptyList(), at(2026, 3, 1), zone)).isNull()
    }

    @Test fun estimateAddsOnlyCountedRidesStartingAtOrAfterBaseline() {
        val baseline = at(2026, 3, 10, 9)
        val r = listOf(reading(baseline, 1000.0))
        val rides = listOf(
            ride(baseline, baseline.plusSeconds(600), 10.0), // starts exactly at baseline: counts
            ride(at(2026, 3, 10, 12), at(2026, 3, 10, 13), 20.0),
            ride(at(2026, 3, 10, 10), at(2026, 3, 10, 11), 99.0, counted = false),
            ride(at(2026, 3, 10, 8), at(2026, 3, 10, 8, 30), 77.0), // before baseline
            ride(at(2026, 3, 10, 20), at(2026, 3, 10, 21), 55.0), // after now
        )
        val e = OdometerEstimator.estimate(r, rides, emptyList(), at(2026, 3, 10, 18), zone)!!
        assertThat(e.gpsKm).isEqualTo(30.0)
        assertThat(e.km).isEqualTo(1030.0)
        assertThat(e.estimatedKm).isEqualTo(0.0)
        assertThat(e.calibration).isEqualTo(1.0)
        assertThat(e.avgDailyKm).isNull()
    }

    @Test fun estimateProRatesARideStraddlingTheBaseline() {
        // Fill-up logged at 09:00 in the middle of a 08:00-10:00 ride of 40 km: only the 20 km after it count.
        val baseline = at(2026, 3, 10, 9)
        val r = listOf(reading(baseline, 1000.0))
        val rides = listOf(
            ride(at(2026, 3, 10, 8), at(2026, 3, 10, 10), 40.0),
            ride(at(2026, 3, 10, 6), at(2026, 3, 10, 9), 30.0), // ends exactly at baseline: nothing after it
            ride(at(2026, 3, 10, 7), at(2026, 3, 10, 7), 5.0), // zero length, before baseline
        )
        val e = OdometerEstimator.estimate(r, rides, emptyList(), at(2026, 3, 10, 18), zone)!!
        assertThat(e.gpsKm).isWithin(1e-9).of(20.0)
        assertThat(e.km).isWithin(1e-9).of(1020.0)
    }

    @Test fun estimateAppliesCalibrationToGps() {
        val r = listOf(
            reading(at(2026, 3, 1), 1000.0),
            reading(at(2026, 3, 10), 1110.0), // actual 110 vs gps 100 -> 1.1
        )
        val rides = listOf(
            ride(at(2026, 3, 2), at(2026, 3, 2, 1), 100.0),
            ride(at(2026, 3, 10, 12), at(2026, 3, 10, 13), 50.0),
        )
        val p = listOf(period(at(2026, 2, 1), null))
        val e = OdometerEstimator.estimate(r, rides, p, at(2026, 3, 10, 18), zone)!!
        assertThat(e.calibration).isWithin(1e-9).of(1.1)
        assertThat(e.gpsKm).isWithin(1e-9).of(55.0)
        assertThat(e.km).isWithin(1e-9).of(1165.0)
    }

    @Test fun estimateCountsOffDaysStrictlyBetweenBaselineDayAndToday() {
        // Baseline Mar 11, now Mar 15: candidates 12,13,14. Tracking touches 12 and 14.
        val r = listOf(reading(at(2026, 3, 1, 12), 1000.0), reading(at(2026, 3, 11, 12), 1100.0))
        val p = listOf(
            period(at(2026, 3, 12, 8), at(2026, 3, 12, 9)),
            period(at(2026, 3, 14, 23, 30), at(2026, 3, 15, 1)),
        )
        val e = OdometerEstimator.estimate(r, emptyList(), p, at(2026, 3, 15, 10), zone)!!
        assertThat(e.avgDailyKm).isEqualTo(10.0)
        assertThat(e.estimatedKm).isEqualTo(10.0) // only Mar 13 is off
        assertThat(e.km).isEqualTo(1110.0)
    }

    @Test fun estimateOffDaysUseZoneNotUtc() {
        // 20:00Z Mar 13 is 02:00 Mar 14 in Dhaka: that is today, not a candidate. UTC code would put it on Mar 13.
        val r = listOf(reading(at(2026, 3, 1, 12), 0.0), reading(at(2026, 3, 10, 12), 90.0))
        val p = listOf(period(Instant.parse("2026-03-13T20:00:00Z"), Instant.parse("2026-03-13T21:00:00Z")))
        val e = OdometerEstimator.estimate(r, emptyList(), p, at(2026, 3, 14, 10), zone)!!
        // candidates 11, 12, 13, none covered in Dhaka -> 3 off days at 10 km
        assertThat(e.estimatedKm).isEqualTo(30.0)
    }

    private val offDayReadings get() =
        listOf(reading(at(2026, 3, 1, 12), 0.0), reading(at(2026, 3, 10, 12), 90.0))

    @Test fun estimatePeriodEndingExactlyAtDayStartDoesNotCoverThatDay() {
        // Ends at Mar 12 00:00, so Mar 12 is still off (Mar 11 is covered).
        val p = listOf(period(at(2026, 3, 11, 5), at(2026, 3, 12, 0)))
        val e = OdometerEstimator.estimate(offDayReadings, emptyList(), p, at(2026, 3, 13, 10), zone)!!
        assertThat(e.estimatedKm).isEqualTo(10.0) // candidates 11, 12; only 12 off
    }

    @Test fun estimatePeriodStartingExactlyAtNextDayStartDoesNotCoverDay() {
        // Starts at Mar 12 00:00, so Mar 11 is still off.
        val p = listOf(period(at(2026, 3, 12, 0), at(2026, 3, 12, 5)))
        val e = OdometerEstimator.estimate(offDayReadings, emptyList(), p, at(2026, 3, 13, 10), zone)!!
        assertThat(e.estimatedKm).isEqualTo(10.0) // candidates 11, 12; only 11 off
    }

    @Test fun estimateBaselineOnTimeTieUsesHigherKm() {
        val t = at(2026, 3, 10, 12)
        val r = listOf(reading(t, 1000.0), reading(t, 1010.0))
        val e = OdometerEstimator.estimate(r, emptyList(), emptyList(), at(2026, 3, 10, 18), zone)!!
        assertThat(e.baselineKm).isEqualTo(1010.0)
    }

    @Test fun estimateCountsRideStartingExactlyAtNow() {
        val now = at(2026, 3, 10, 18)
        val r = listOf(reading(at(2026, 3, 10, 9), 1000.0))
        val e = OdometerEstimator.estimate(r, listOf(ride(now, now.plusSeconds(600), 12.0)), emptyList(), now, zone)!!
        assertThat(e.gpsKm).isEqualTo(12.0)
    }

    @Test fun drivenSinceRefuelOdometerTieUsesLatestTime() {
        // Same odometer: result is the same number either way, so check via differing fill-up order only.
        val f = listOf(
            fill(LocalDateTime.of(2026, 3, 5, 9, 0), 17880.0),
            fill(LocalDateTime.of(2026, 3, 1, 9, 0), 17880.0),
        )
        assertThat(OdometerEstimator.drivenSinceRefuel(18000.0, f)).isEqualTo(120.0)
    }

    @Test fun estimateTodayNeverCountsAndSameDayHasNoOffDays() {
        val r = listOf(reading(at(2026, 3, 1, 12), 0.0), reading(at(2026, 3, 10, 12), 90.0))
        val e = OdometerEstimator.estimate(r, emptyList(), emptyList(), at(2026, 3, 11, 12), zone)!!
        assertThat(e.estimatedKm).isEqualTo(0.0) // today is Mar 11, nothing strictly between
        val e2 = OdometerEstimator.estimate(r, emptyList(), emptyList(), at(2026, 3, 12, 12), zone)!!
        assertThat(e2.estimatedKm).isEqualTo(10.0) // only Mar 11
    }

    @Test fun estimateOpenEndedPeriodCoversAllLaterDays() {
        val r = listOf(reading(at(2026, 3, 1, 12), 0.0), reading(at(2026, 3, 10, 12), 90.0))
        val p = listOf(period(at(2026, 3, 9), null))
        val e = OdometerEstimator.estimate(r, emptyList(), p, at(2026, 3, 20, 12), zone)!!
        assertThat(e.estimatedKm).isEqualTo(0.0)
    }

    @Test fun estimateOffDaysWithNullAvgAddNothing() {
        val r = listOf(reading(at(2026, 3, 10, 12), 500.0))
        val e = OdometerEstimator.estimate(r, emptyList(), emptyList(), at(2026, 3, 20, 12), zone)!!
        assertThat(e.avgDailyKm).isNull()
        assertThat(e.estimatedKm).isEqualTo(0.0)
        assertThat(e.km).isEqualTo(500.0)
    }

    // ---- drivenSinceRefuel ----

    @Test fun drivenSinceRefuelFromHighestOdometer() {
        val f = listOf(
            fill(LocalDateTime.of(2026, 3, 1, 9, 0), 17000.0),
            fill(LocalDateTime.of(2026, 3, 5, 9, 0), 17880.0),
        )
        assertThat(OdometerEstimator.drivenSinceRefuel(18192.0, f)).isEqualTo(312.0)
    }

    @Test fun drivenSinceRefuelUsesHighestOdometerEvenIfBackdatedOrPartial() {
        val f = listOf(
            fill(LocalDateTime.of(2026, 3, 9, 9, 0), 17500.0),
            fill(LocalDateTime.of(2026, 3, 1, 9, 0), 17880.0, full = false),
        )
        assertThat(OdometerEstimator.drivenSinceRefuel(18000.0, f)).isEqualTo(120.0)
    }

    @Test fun drivenSinceRefuelNullWithoutFillUpsAndNeverNegative() {
        assertThat(OdometerEstimator.drivenSinceRefuel(100.0, emptyList())).isNull()
        val f = listOf(fill(LocalDateTime.of(2026, 3, 1, 9, 0), 500.0))
        assertThat(OdometerEstimator.drivenSinceRefuel(400.0, f)).isEqualTo(0.0)
    }
}
