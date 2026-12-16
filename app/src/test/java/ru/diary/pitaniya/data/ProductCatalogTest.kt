package ru.diary.pitaniya.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.diary.pitaniya.backup.DiaryBackupCodec
import ru.diary.pitaniya.backup.DiaryBackupManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProductCatalogTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()
    private val databases = mutableListOf<DiaryDatabase>()
    private val databaseNames = mutableListOf<String>()

    @After
    fun closeDatabases() {
        databases.forEach(DiaryDatabase::close)
        databaseNames.forEach(context::deleteDatabase)
    }

    @Test
    fun normalizesSupportedBarcodesPreservingLeadingZeroesAndRejectsBadCheckDigit() {
        assertEquals(
            "4607053473544",
            ProductCatalogRepository.normalizeBarcode(" 4607-0534 73544 "),
        )
        assertEquals("00000000", ProductCatalogRepository.normalizeBarcode("00 000000"))
        assertNull(ProductCatalogRepository.normalizeBarcode("4607053473545"))
        assertEquals("12345", ProductCatalogRepository.normalizeBarcode("12345"))
        assertEquals("MILK-01", ProductCatalogRepository.normalizeBarcode(" milk-01 "))
        assertNull(ProductCatalogRepository.normalizeBarcode("milk@01"))
    }

    @Test
    fun localBarcodeLookupPreventsAnyRemoteRequest() = runBlocking {
        val remote = FakeRemoteSource()
        val c0r = FakeRemoteSource()
        val repository = ProductCatalogRepository(openDatabase(), remote, c0r)
        val saved = repository.createManualProduct(sampleProduct(barcode = TEST_BARCODE))

        val result = repository.searchByBarcode("4607053473544")

        assertTrue(result is ProductLookup.Found)
        assertTrue((result as ProductLookup.Found).fromLocalDatabase)
        assertEquals(saved.id, result.product.id)
        assertEquals(0, remote.calls)
        assertEquals(0, c0r.calls)
    }

    @Test
    fun localCode39AndManualBarcodeUseTheSameCatalogLookup() = runBlocking {
        val remote = FakeRemoteSource()
        val repository = repository(remote)
        val saved = repository.createManualProduct(sampleProduct(barcode = "MILK-01"))

        val result = repository.searchByBarcode(" milk-01 ") as ProductLookup.Found

        assertTrue(result.fromLocalDatabase)
        assertEquals(saved.id, result.product.id)
        assertEquals(0, remote.calls)
    }

    @Test
    fun incompleteLocalC0rProductCanBeEnrichedFromOpenFoodFacts() = runBlocking {
        val database = openDatabase()
        val local = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            protein = null,
        ).copy(source = ProductSources.C0R, sourceId = "c0r-local")
        database.productDao().insertIfAbsent(local)
        val offProduct = local.copy(
            id = 0,
            source = ProductSources.OPEN_FOOD_FACTS,
            sourceId = null,
            proteinPer100 = 3.0,
        )
        val off = FakeRemoteSource(offProduct)
        val c0r = FakeRemoteSource()
        val repository = ProductCatalogRepository(database, off, c0r)

        val result = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(3.0, result.product.proteinPer100!!, 0.0)
        assertEquals(1, off.calls)
        assertEquals(0, c0r.calls)
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun missingNetworkIsReportedWithoutLosingCatalogLookup() {
        val repository = repository(object : ProductRemoteSource {
            override suspend fun findByBarcode(barcode: String): ProductEntity? {
                throw java.io.IOException("No internet")
            }
        })

        assertThrows(java.io.IOException::class.java) {
            runBlocking { repository.searchByBarcode(TEST_BARCODE) }
        }
    }

    @Test
    fun localNameSearchMatchesBrandCaseInsensitivelyAndIgnoresExtraSpaces() = runBlocking {
        val repository = repository()
        repository.createManualProduct(sampleProduct(name = "Овсяное молоко", brand = "Белый   Дом"))

        val results = repository.observeProducts("  БЕЛЫЙ   дом ").first()

        assertEquals(1, results.size)
        assertEquals("Овсяное молоко", results.single().name)
    }

    @Test
    fun duplicateBarcodeCannotCreateSecondProduct() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        repository.createManualProduct(sampleProduct(barcode = TEST_BARCODE))

        assertThrows(DuplicateProductException::class.java) {
            runBlocking { repository.createManualProduct(sampleProduct(name = "Дубликат", barcode = TEST_BARCODE)) }
        }
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun remoteHitIsSavedAndSubsequentLookupUsesTheSavedProduct() = runBlocking {
        val remoteProduct = sampleProduct(
            name = "Молоко Простоквашино",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = null,
        ).copy(
            packageQuantity = 930.0,
            packageUnit = "мл",
            source = ProductSources.OPEN_FOOD_FACTS,
        )
        val remote = FakeRemoteSource(remoteProduct)
        val repository = repository(remote)

        val first = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found
        val second = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertFalse(first.fromLocalDatabase)
        assertTrue(second.fromLocalDatabase)
        assertEquals(1, remote.calls)
        assertNull(second.product.caloriesPer100)
        assertEquals("мл", second.product.packageUnit)
    }

    @Test
    fun incompleteOpenFoodFactsProductIsEnrichedByC0rWithoutDuplicates() = runBlocking {
        val offProduct = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = 52.0,
            protein = null,
            fat = 2.5,
            carbs = null,
        ).copy(category = "молочные продукты", source = ProductSources.OPEN_FOOD_FACTS)
        val c0rProduct = offProduct.copy(
            caloriesPer100 = 60.0,
            proteinPer100 = 3.0,
            fatPer100 = 3.2,
            carbsPer100 = 4.7,
            source = ProductSources.C0R,
            sourceId = "p_123",
        )
        val off = FakeRemoteSource(offProduct)
        val c0r = FakeRemoteSource(c0rProduct)
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, off, c0r)

        val first = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found
        val second = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(52.0, first.product.caloriesPer100!!, 0.0)
        assertEquals(3.0, first.product.proteinPer100!!, 0.0)
        assertEquals(2.5, first.product.fatPer100!!, 0.0)
        assertEquals(4.7, first.product.carbsPer100!!, 0.0)
        assertEquals(ProductSources.C0R, first.product.source)
        assertEquals("p_123", first.product.sourceId)
        assertEquals(first.product.id, second.product.id)
        assertEquals(1, database.productDao().count())
        assertEquals(1, off.calls)
        assertEquals(1, c0r.calls)
    }

    @Test
    fun manualValuesArePreservedWhileC0rFillsOnlyMissingNutrients() = runBlocking {
        val manual = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = 70.0,
            protein = null,
            fat = 2.5,
            carbs = 4.7,
        )
        val c0r = FakeRemoteSource(
            manual.copy(
                caloriesPer100 = 60.0,
                proteinPer100 = 3.0,
                fatPer100 = 3.2,
                carbsPer100 = 5.0,
                source = ProductSources.C0R,
                sourceId = "p_manual_fill",
            ),
        )
        val repository = ProductCatalogRepository(openDatabase(), FakeRemoteSource(), c0r)
        val saved = repository.createManualProduct(manual)

        val result = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(saved.id, result.product.id)
        assertEquals(70.0, result.product.caloriesPer100!!, 0.0)
        assertEquals(3.0, result.product.proteinPer100!!, 0.0)
        assertEquals(2.5, result.product.fatPer100!!, 0.0)
        assertEquals(4.7, result.product.carbsPer100!!, 0.0)
        assertEquals(ProductSources.MANUAL, result.product.source)
        assertTrue(result.product.isManuallyEdited)
    }

    @Test
    fun nutrientsFromDifferentMassAndVolumeBasesAreNotMixed() = runBlocking {
        val offProduct = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = null,
            protein = 3.2,
            fat = null,
            carbs = null,
        ).copy(unit = "мл", source = ProductSources.OPEN_FOOD_FACTS)
        val c0rProduct = offProduct.copy(
            category = "молочные продукты",
            caloriesPer100 = 60.0,
            proteinPer100 = 3.0,
            fatPer100 = 3.2,
            carbsPer100 = 4.7,
            unit = "г",
            source = ProductSources.C0R,
            sourceId = "p_volume",
        )
        val result = repository(FakeRemoteSource(offProduct), FakeRemoteSource(c0rProduct))
            .searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals("мл", result.product.unit)
        assertNull(result.product.caloriesPer100)
        assertEquals(3.2, result.product.proteinPer100!!, 0.0)
        assertNull(result.product.fatPer100)
        assertNull(result.product.carbsPer100)
    }

    @Test
    fun conflictingRemoteProductsAreNotMerged() = runBlocking {
        val offProduct = sampleProduct(
            name = "Йогурт клубничный",
            barcode = TEST_BARCODE,
            calories = 90.0,
            protein = null,
            fat = 3.0,
            carbs = null,
        ).copy(source = ProductSources.OPEN_FOOD_FACTS)
        val c0rProduct = sampleProduct(
            name = "Йогурт натуральный",
            barcode = TEST_BARCODE,
            calories = 60.0,
            protein = 4.0,
            fat = 2.0,
            carbs = 5.0,
        ).copy(source = ProductSources.C0R, sourceId = "p_conflict")
        val database = openDatabase()
        val result = ProductCatalogRepository(
            database,
            FakeRemoteSource(offProduct),
            FakeRemoteSource(c0rProduct),
        ).searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals("Йогурт клубничный", result.product.name)
        assertEquals(90.0, result.product.caloriesPer100!!, 0.0)
        assertNull(result.product.proteinPer100)
        assertTrue(result.warning.orEmpty().contains("другой товар"))
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun c0rRateLimitKeepsOpenFoodFactsResultAndSurfacesWarning() = runBlocking {
        val offProduct = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = 52.0,
            protein = null,
        ).copy(source = ProductSources.OPEN_FOOD_FACTS)
        val c0r = FakeRemoteSource().apply { failure = C0rApiException(429) }
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource(offProduct), c0r)

        val result = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(ProductSources.OPEN_FOOD_FACTS, result.product.source)
        assertEquals(52.0, result.product.caloriesPer100!!, 0.0)
        assertNull(result.product.proteinPer100)
        assertTrue(result.warning.orEmpty().contains("HTTP 429"))
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun c0rUnauthorizedKeepsOpenFoodFactsResultAndSurfacesWarning() = runBlocking {
        val offProduct = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
            calories = 52.0,
            protein = null,
        ).copy(source = ProductSources.OPEN_FOOD_FACTS)
        val c0r = FakeRemoteSource().apply { failure = C0rApiException(401) }
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource(offProduct), c0r)

        val result = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(ProductSources.OPEN_FOOD_FACTS, result.product.source)
        assertEquals(52.0, result.product.caloriesPer100!!, 0.0)
        assertNull(result.product.proteinPer100)
        assertTrue(result.warning.orEmpty().contains("HTTP 401"))
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun c0rCanSupplyProductWhenOpenFoodFactsIsOffline() = runBlocking {
        val c0rProduct = sampleProduct(
            name = "Молоко 2,5%",
            brand = "Простоквашино",
            barcode = TEST_BARCODE,
        ).copy(source = ProductSources.C0R, sourceId = "p_offline")
        val off = FakeRemoteSource().apply { failure = java.io.IOException("No internet") }
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, off, FakeRemoteSource(c0rProduct))

        val result = repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found

        assertEquals(ProductSources.C0R, result.product.source)
        assertEquals("p_offline", result.product.sourceId)
        assertTrue(result.warning.orEmpty().contains("Open Food Facts недоступен"))
        assertEquals(1, database.productDao().count())
    }

    @Test
    fun importedNutrientsAreNotMixedAcrossMassAndVolumeBases() = runBlocking {
        val repository = repository()
        val sourceId = "fdc-basis-change"
        val original = sampleProduct()
            .copy(source = ProductSources.USDA, sourceId = sourceId, unit = "г")
        assertEquals(ImportedProductResult.ADDED, repository.importProduct(original))

        val updated = original.copy(
            unit = "мл",
            caloriesPer100 = null,
            proteinPer100 = 3.2,
            fatPer100 = null,
            carbsPer100 = null,
            fiberPer100 = null,
            sugarPer100 = null,
            saltPer100 = null,
            saturatedFatPer100 = null,
        )
        assertEquals(ImportedProductResult.UPDATED, repository.importProduct(updated))

        val saved = repository.getProductBySourceId(ProductSources.USDA, sourceId)!!
        assertEquals("мл", saved.unit)
        assertNull(saved.caloriesPer100)
        assertEquals(3.2, saved.proteinPer100!!, 0.0)
        assertNull(saved.fatPer100)
        assertNull(saved.carbsPer100)
    }

    @Test
    fun missingRemoteProductReturnsNotFound() = runBlocking {
        val remote = FakeRemoteSource(null)

        assertEquals(ProductLookup.NotFound, repository(remote).searchByBarcode(TEST_BARCODE))
        assertEquals(1, remote.calls)
    }

    @Test
    fun openFoodFactsParserKeepsMissingNutrientsNullAndRejectsWrongBarcode() {
        val response = """
            {
              "status": "success",
              "code": "$TEST_BARCODE",
              "product": {
                "code": "$TEST_BARCODE",
                "product_name": "Молоко",
                "brands": "Простоквашино",
                "product_quantity": 930,
                "product_quantity_unit": "ml",
                "nutriments": {"proteins_100ml": 3.0, "saturated-fat_100ml": 1.5}
              }
            }
        """.trimIndent()

        val parsed = OpenFoodFactsSource.parseProductResponse(TEST_BARCODE, response)
        assertEquals("Молоко", parsed?.name)
        assertEquals(3.0, parsed?.proteinPer100)
        assertEquals(1.5, parsed?.saturatedFatPer100)
        assertNull(parsed?.caloriesPer100)
        assertNull(
            OpenFoodFactsSource.parseProductResponse(
                TEST_BARCODE,
                """{"status":0,"code":"$TEST_BARCODE","product":null}""",
            ),
        )
        assertThrows(java.io.IOException::class.java) {
            OpenFoodFactsSource.parseProductResponse(
                TEST_BARCODE,
                response.replace(TEST_BARCODE, "4607053473545"),
            )
        }
    }

    @Test
    fun c0rParserStoresStableIdAndKeepsUnknownValuesNullOn100Grams() {
        val response = """
            {
              "found": true,
              "barcode": "$TEST_BARCODE",
              "product": {
                "id": "p_4421903",
                "barcode": "$TEST_BARCODE",
                "name": "Молоко 2,5%",
                "brands": "Простоквашино",
                "nutrition": {
                  "calories": 52.0,
                  "proteins": 3.0,
                  "fats": 2.5,
                  "carbs": 4.7,
                  "fiber": null,
                  "sugar": null
                },
                "food_group": "dairy"
              }
            }
        """.trimIndent()

        val product = C0rFoodSource.parseProductResponse(TEST_BARCODE, response)!!

        assertEquals(ProductSources.C0R, product.source)
        assertEquals("p_4421903", product.sourceId)
        assertEquals(TEST_BARCODE, product.barcode)
        assertEquals("г", product.unit)
        assertEquals(52.0, product.caloriesPer100!!, 0.0)
        assertEquals(3.0, product.proteinPer100!!, 0.0)
        assertEquals(2.5, product.fatPer100!!, 0.0)
        assertEquals(4.7, product.carbsPer100!!, 0.0)
        assertNull(product.fiberPer100)
        assertNull(product.sugarPer100)
        assertNull(product.saltPer100)
        assertNull(product.packageQuantity)
    }

    @Test
    fun c0rParserHandlesNotFoundAndRejectsBarcodeMismatch() {
        assertNull(
            C0rFoodSource.parseProductResponse(
                TEST_BARCODE,
                """{"found":false,"barcode":"$TEST_BARCODE","product":null}""",
            ),
        )
        val wrongBarcodeResponse = """
            {
              "found": true,
              "product": {
                "id": "p_wrong",
                "barcode": "4607053473545",
                "name": "Другой продукт",
                "nutrition": {}
              }
            }
        """.trimIndent()
        assertThrows(java.io.IOException::class.java) {
            C0rFoodSource.parseProductResponse(TEST_BARCODE, wrongBarcodeResponse)
        }
    }

    @Test
    fun malformedOpenFoodFactsJsonLineIsReportedAndValidRowsStillImport() = runBlocking {
        val repository = repository()
        val importer = ProductCatalogImportManager(repository)
        val content = """
            {"code":"$TEST_BARCODE","product_name":"Молоко","nutriments":{}}
            {broken
        """.trimIndent()

        val progress = importer.import(
            ByteArrayInputStream(content.toByteArray()),
            "products.jsonl",
        ).last()

        assertTrue(progress.isComplete)
        assertEquals(1, progress.report.added)
        assertEquals(1, progress.report.errors)
        assertEquals(1, repository.observeProducts("").first().size)
    }

    @Test
    fun gzipOpenFoodFactsImportStreamsAndSavesProducts() = runBlocking {
        val repository = repository()
        val importer = ProductCatalogImportManager(repository)
        val bytes = ByteArrayOutputStream().also { output ->
            GZIPOutputStream(output).use {
                it.write("""{"code":"$TEST_BARCODE","product_name":"Молоко","nutriments":{}}""".toByteArray())
                it.write('\n'.code)
            }
        }.toByteArray()

        val result = importer.import(ByteArrayInputStream(bytes), "products.jsonl.gz").last()

        assertEquals(1, result.report.added)
        assertEquals(TEST_BARCODE, repository.observeProducts("").first().single().barcode)
    }

    @Test
    fun usdaCsvFilesJoinByFdcIdWithoutLoadingTheWholeDataset() = runBlocking {
        val repository = repository()
        val importer = ProductCatalogImportManager(repository)
        fun import(file: String, csv: String) = runBlocking {
            importer.import(ByteArrayInputStream(csv.toByteArray()), file).last()
        }

        import(
            "food.csv",
            "fdc_id,data_type,description\n" +
                "123,Branded Food,\"Milk, low fat\"\n",
        )
        import(
            "branded_food.csv",
            "fdc_id,brand_owner,brand_name,gtin_upc,branded_food_category,package_weight\n" +
                "123,Owner,Brand,$TEST_BARCODE,Dairy,\"1 L\"\n",
        )
        import(
            "food_nutrient.csv",
            "id,fdc_id,nutrient_id,amount\n" +
                "1,123,1008,42\n" +
                "2,123,1003,3.2\n" +
                "3,123,1093,200\n" +
                "4,123,1258,1.1\n",
        )

        val product = repository.observeProducts("").first().single()
        assertEquals("Milk, low fat", product.name)
        assertEquals(TEST_BARCODE, product.barcode)
        assertEquals(42.0, product.caloriesPer100)
        assertEquals(3.2, product.proteinPer100)
        assertEquals(0.5, product.saltPer100)
        assertEquals(1.1, product.saturatedFatPer100)
    }

    @Test
    fun manuallyEditedProductRequiresConfirmationBeforeRefresh() = runBlocking {
        val initial = sampleProduct(
            name = "Молоко",
            barcode = TEST_BARCODE,
            calories = 50.0,
        ).copy(source = ProductSources.OPEN_FOOD_FACTS)
        val remote = FakeRemoteSource(initial)
        val repository = repository(remote)
        val fetched = (repository.searchByBarcode(TEST_BARCODE) as ProductLookup.Found).product
        val edited = repository.updateManualProduct(fetched.copy(name = "Моё молоко", caloriesPer100 = 70.0))
        remote.product = initial.copy(name = "Молоко из API", caloriesPer100 = 45.0)
        val candidate = repository.fetchRefreshCandidate(edited.id)

        assertThrows(ManualProductOverwriteException::class.java) {
            runBlocking { repository.applyRefresh(edited.id, candidate, confirmManualChanges = false) }
        }
        assertEquals("Моё молоко", repository.getProduct(edited.id)?.name)
        assertEquals(70.0, repository.getProduct(edited.id)?.caloriesPer100)

        val accepted = repository.applyRefresh(edited.id, candidate, confirmManualChanges = true)
        assertEquals("Молоко из API", accepted.name)
        assertFalse(accepted.isManuallyEdited)
    }

    @Test
    fun productNutritionScalesToDiaryQuantityAndUnknownValuesStayNull() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        val saved = repository.createManualProduct(
            sampleProduct(calories = 160.0, protein = 10.0, fat = null, carbs = 20.0),
        )
        val portion = ProductCatalogRepository.calculateMealNutrition(saved, 250.0)
        assertEquals(400.0, portion.calories!!, 0.0)
        assertEquals(25.0, portion.protein!!, 0.0)
        assertNull(portion.fat)
        assertEquals(50.0, portion.carbs!!, 0.0)

        val id = repository.addProductToDiary(saved.id, 250.0, "г", "Обед")
        val meal = database.diaryDao().getMeal(id)!!
        assertEquals(saved.id, meal.productId)
        assertEquals(400.0, meal.calories!!, 0.0)
        assertNull(meal.fat)

        DiaryRepository(database).updateMeal(meal.copy(quantity = 100.0))
        assertEquals(160.0, database.diaryDao().getMeal(id)?.calories!!, 0.0)
    }

    @Test
    fun supportsServingPieceMassVolumeAndExplicitDensityWithoutAssumingMlEqualsGram() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        val product = repository.createManualProduct(sampleProduct(calories = 150.0))

        val portionId = repository.addProductToDiary(
            product.id,
            quantity = 0.5,
            unit = NutritionCalculator.PORTION_UNIT,
            meal = "Завтрак",
            explicitEquivalent = 200.0,
        )
        val pieceId = repository.addProductToDiary(
            product.id,
            quantity = 1.5,
            unit = NutritionCalculator.PIECE_UNIT,
            meal = "Перекус",
            explicitEquivalent = 120.0,
        )
        assertEquals(150.0, database.diaryDao().getMeal(portionId)!!.calories!!, 0.0)
        assertEquals(270.0, database.diaryDao().getMeal(pieceId)!!.calories!!, 0.0)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.addProductToDiary(product.id, 100.0, "мл", "Обед")
            }
        }
        val densityId = repository.addProductToDiary(
            product.id,
            quantity = 100.0,
            unit = "мл",
            meal = "Обед",
            densityGramsPerMl = 1.05,
        )
        assertEquals(157.5, database.diaryDao().getMeal(densityId)!!.calories!!, 0.000001)
        assertEquals(1.05, database.diaryDao().getMeal(densityId)!!.densityGramsPerMl!!, 0.0)
    }

    @Test
    fun kilogramsAndLitersUseTheirCorrectBaseUnits() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        val gramsProduct = repository.createManualProduct(sampleProduct(calories = 150.0))
        val kgId = repository.addProductToDiary(gramsProduct.id, 0.2, "кг", "Обед")
        assertEquals(300.0, database.diaryDao().getMeal(kgId)!!.calories!!, 0.0)

        val mlProduct = repository.createManualProduct(
            sampleProduct(name = "Напиток", calories = 20.0).copy(unit = "мл"),
        )
        val literId = repository.addProductToDiary(mlProduct.id, 0.25, "л", "Ужин")
        assertEquals(50.0, database.diaryDao().getMeal(literId)!!.calories!!, 0.0)
    }

    @Test
    fun dailyAndMealTotalsUseOnlyTheirDateAndSnapshotsSurviveCatalogChanges() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        val product = repository.createManualProduct(
            sampleProduct(calories = 100.0, protein = 10.0, fat = 5.0, carbs = 20.0),
        )
        val dayOne = 1_700_000_000_000L
        val dayTwo = dayOne + 86_400_000L
        val firstId = repository.addProductToDiary(product.id, 100.0, "г", "Завтрак", createdAtMillis = dayOne)
        repository.addProductToDiary(product.id, 200.0, "г", "Ужин", createdAtMillis = dayOne)
        repository.addProductToDiary(product.id, 50.0, "г", "Завтрак", createdAtMillis = dayTwo)

        repository.updateManualProduct(product.copy(caloriesPer100 = 500.0))
        val first = database.diaryDao().getMeal(firstId)!!
        assertEquals(100.0, first.calories!!, 0.0)
        assertEquals(100.0, first.caloriesPer100!!, 0.0)

        val dayOneMeals = database.diaryDao().getAllMeals().filter { it.createdAtMillis == dayOne }
        val total = NutritionCalculator.totals(dayOneMeals)
        assertEquals(300.0, total.calories.knownAmount!!, 0.0)
        assertEquals(30.0, total.protein.knownAmount!!, 0.0)
        val breakfast = NutritionCalculator.totals(dayOneMeals.filter { it.meal == "Завтрак" })
        assertEquals(100.0, breakfast.calories.knownAmount!!, 0.0)
        val dayTwoMeals = database.diaryDao().getAllMeals().filter { it.createdAtMillis == dayTwo }
        assertEquals(50.0, NutritionCalculator.totals(dayTwoMeals).calories.knownAmount!!, 0.0)
    }

    @Test
    fun removingMealImmediatelyRemovesItFromTotals() = runBlocking {
        val database = openDatabase()
        val repository = ProductCatalogRepository(database, FakeRemoteSource())
        val product = repository.createManualProduct(sampleProduct(calories = 100.0))
        val id = repository.addProductToDiary(product.id, 100.0, "г", "Завтрак")
        val dao = database.diaryDao()
        assertEquals(100.0, NutritionCalculator.totals(dao.getAllMeals()).calories.knownAmount!!, 0.0)

        dao.deleteMeal(id)

        assertEquals(0.0, NutritionCalculator.totals(dao.getAllMeals()).calories.knownAmount!!, 0.0)
    }

    @Test
    fun oldVersionTwoBackupKeepsDiaryAndUpgradesStoredNutritionSnapshots() {
        val backup = DiaryBackupCodec.decode(
            """
            {
              "formatVersion": 2,
              "createdAt": "2026-12-16T00:00:00Z",
              "meals": [{
                "name": "Исторический продукт", "detail": "", "calories": 300,
                "protein": 20, "fat": 10, "carbs": 30, "meal": "Завтрак",
                "quantity": 200, "unit": "г", "createdAtMillis": 1, "id": 1,
                "caloriesPer100": 150, "proteinPer100": 10, "fatPer100": 5, "carbsPer100": 15
              }],
              "waterEntries": [],
              "settings": [{"key": "theme", "value": "pink", "updatedAtMillis": 1}],
              "products": []
            }
            """.trimIndent(),
        )

        assertEquals(DiaryBackupCodec.FORMAT_VERSION, backup.formatVersion)
        assertEquals("г", backup.meals.single().nutritionUnit)
        assertEquals(300.0, backup.meals.single().calories!!, 0.0)
        assertEquals(1.0, backup.meals.single().unitEquivalent!!, 0.0)
    }

    @Test
    fun backupRestoresCatalogFavoritesAndMealProductReferences() = runBlocking {
        val source = openDatabase()
        val sourceRepository = ProductCatalogRepository(source, FakeRemoteSource())
        val savedProduct = sourceRepository.createManualProduct(sampleProduct(barcode = TEST_BARCODE, calories = 55.0))
        sourceRepository.setFavorite(savedProduct.id, true)
        sourceRepository.addProductToDiary(savedProduct.id, 150.0, "г", "Завтрак")
        source.diaryDao().putSetting(AppSetting(DiaryRepository.THEME_KEY, "pink"))

        val encoded = DiaryBackupManager(source).createBackup()
        val decoded = DiaryBackupCodec.decode(encoded)
        val destination = openDatabase()
        DiaryBackupManager(destination).restoreBackup(decoded)

        val restoredProduct = destination.productDao().getByBarcode(TEST_BARCODE)!!
        val restoredMeal = destination.diaryDao().getAllMeals().single()
        assertTrue(restoredProduct.isFavorite)
        assertEquals(savedProduct.id, restoredMeal.productId)
        assertEquals(82.5, restoredMeal.calories!!, 0.0)
    }

    @Test
    fun roomMigrationPreservesLegacyDiaryRowsAndAddsCatalogTables() {
        val name = "legacy-${UUID.randomUUID()}.db"
        databaseNames += name
        val legacy = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        legacy.execSQL(
            """
            CREATE TABLE `meal_entries` (
                `name` TEXT NOT NULL, `detail` TEXT NOT NULL, `calories` INTEGER NOT NULL,
                `protein` INTEGER NOT NULL, `fat` INTEGER NOT NULL, `carbs` INTEGER NOT NULL,
                `meal` TEXT NOT NULL, `quantity` REAL NOT NULL, `unit` TEXT NOT NULL,
                `createdAtMillis` INTEGER NOT NULL, `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL
            )
            """.trimIndent(),
        )
        legacy.execSQL(
            "INSERT INTO meal_entries VALUES ('Старый завтрак','Сохранён',120,5,3,14,'Завтрак',100,'г',1234,1)",
        )
        legacy.execSQL(
            """
            CREATE TABLE `water_entries` (
                `amountMl` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL,
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL
            )
            """.trimIndent(),
        )
        legacy.execSQL("CREATE TABLE `app_settings` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`key`))")
        legacy.execSQL("INSERT INTO app_settings VALUES ('theme','pink',1234)")
        legacy.version = 1
        legacy.close()

        val migrated = Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .addMigrations(
                DiaryDatabase.MIGRATION_1_2,
                DiaryDatabase.MIGRATION_2_3,
                DiaryDatabase.MIGRATION_3_4,
                DiaryDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        databases += migrated

        val meal = runBlocking { migrated.diaryDao().getMeal(1)!! }
        assertEquals("Старый завтрак", meal.name)
        assertEquals(120.0, meal.calories!!, 0.0)
        assertNull(meal.productId)
        assertEquals(0, runBlocking { migrated.productDao().count() })
    }

    private fun repository(
        remote: ProductRemoteSource = FakeRemoteSource(),
        c0r: ProductRemoteSource? = null,
    ): ProductCatalogRepository = ProductCatalogRepository(openDatabase(), remote, c0r)

    private fun openDatabase(): DiaryDatabase {
        val name = "catalog-${UUID.randomUUID()}.db"
        databaseNames += name
        return Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
            .also(databases::add)
    }

    private fun sampleProduct(
        name: String = "Йогурт",
        brand: String? = "Ферма",
        barcode: String? = null,
        calories: Double? = 80.0,
        protein: Double? = 4.0,
        fat: Double? = 3.0,
        carbs: Double? = 6.0,
    ) = ProductEntity(
        barcode = barcode,
        name = name,
        nameKey = ProductCatalogRepository.normalizeSearchText(name),
        brand = brand,
        brandKey = brand?.let(ProductCatalogRepository::normalizeSearchText),
        caloriesPer100 = calories,
        proteinPer100 = protein,
        fatPer100 = fat,
        carbsPer100 = carbs,
        unit = "г",
        source = ProductSources.MANUAL,
    )

    private class FakeRemoteSource(var product: ProductEntity? = null) : ProductRemoteSource {
        var calls = 0
        var failure: java.io.IOException? = null

        override suspend fun findByBarcode(barcode: String): ProductEntity? {
            calls++
            failure?.let { throw it }
            return product
        }
    }

    companion object {
        private const val TEST_BARCODE = "4607053473544"
    }
}
