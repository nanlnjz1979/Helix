import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.model.FailureHandling
import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI
import internal.GlobalVariable
import org.openqa.selenium.Keys

String fromEnvironment(String name, String profileValue) {
    String environmentValue = System.getenv(name)
    return environmentValue?.trim() ? environmentValue.trim() : (profileValue ?: '')
}

String baseUrl = fromEnvironment('HELIX_BASE_URL', GlobalVariable.HELIX_BASE_URL as String).replaceAll('/+$', '')
String adminEmail = fromEnvironment('HELIX_ADMIN_EMAIL', GlobalVariable.HELIX_ADMIN_EMAIL as String)
String adminPassword = fromEnvironment('HELIX_ADMIN_PASSWORD', GlobalVariable.HELIX_ADMIN_PASSWORD as String)
String configuredPrefix = fromEnvironment('KATALON_CATEGORY_PREFIX', GlobalVariable.KATALON_CATEGORY_PREFIX as String)
String prefix = configuredPrefix ?: categoryPrefix
String categoryName = "${prefix}-${System.currentTimeMillis()}"

WebUI.comment('Starting Helix administrator strategy category test.')
WebUI.verifyNotEqual(baseUrl, '', FailureHandling.STOP_ON_FAILURE)
WebUI.verifyNotEqual(adminEmail, '', 'HELIX_ADMIN_EMAIL is required', FailureHandling.STOP_ON_FAILURE)
WebUI.verifyNotEqual(adminPassword, '', 'HELIX_ADMIN_PASSWORD is required', FailureHandling.STOP_ON_FAILURE)

WebUI.openBrowser('')
try {
    // Capture the actual create response without adding an API-only test path.
    WebUI.navigateToUrl("${baseUrl}/login")
    WebUI.waitForElementVisible(findTestObject('Admin Login Page/input_Email'), 30)
    WebUI.setText(findTestObject('Admin Login Page/input_Email'), adminEmail)
    WebUI.setText(findTestObject('Admin Login Page/input_Password'), adminPassword)
    WebUI.click(findTestObject('Admin Login Page/button_Login'))

    WebUI.waitForPageLoad(30)
    WebUI.navigateToUrl("${baseUrl}/admin/categories")
    WebUI.waitForElementVisible(findTestObject('Admin Categories Page/header_StrategyCategories'), 30)
    WebUI.verifyElementVisible(findTestObject('Admin Categories Page/button_CreateCategory'))

    WebUI.executeJavaScript('''
        if (!window.__katalonCategoryFetchWrapped) {
            const originalFetch = window.fetch;
            window.fetch = function(input, init) {
                const requestUrl = typeof input === 'string' ? input : (input && input.url) || '';
                const requestMethod = ((init && init.method) || (input && input.method) || 'GET').toUpperCase();
                return originalFetch.apply(this, arguments).then(function(response) {
                    if (requestMethod === 'POST' && requestUrl.indexOf('/api/v1/admin/strategy-categories') >= 0) {
                        window.__katalonCategoryCreateStatus = response.status;
                    }
                    return response;
                });
            };
            window.__katalonCategoryFetchWrapped = true;
        }
        return true;
    ''', [])

    WebUI.click(findTestObject('Admin Categories Page/button_CreateCategory'))
    WebUI.waitForElementVisible(findTestObject('Admin Categories Page/input_CategoryName'), 10)
    WebUI.setText(findTestObject('Admin Categories Page/input_CategoryName'), categoryName)
    WebUI.setText(findTestObject('Admin Categories Page/input_CategoryDescription'), categoryDescription)
    WebUI.setText(findTestObject('Admin Categories Page/input_CategoryTag'), categoryTag)
    WebUI.sendKeys(findTestObject('Admin Categories Page/input_CategoryTag'), Keys.chord(Keys.ENTER))
    WebUI.click(findTestObject('Admin Categories Page/select_Visibility'))
    WebUI.click(findTestObject('Admin Categories Page/option_Public'))
    WebUI.click(findTestObject('Admin Categories Page/button_SubmitCreateCategory'))

    WebUI.waitForElementVisible(findTestObject('Admin Categories Page/toast_CategoryCreated'), 30)
    WebUI.waitForElementVisible(findTestObject('Admin Categories Page/table_CategoryList'), 30)
    WebUI.verifyTextPresent(categoryName, false, FailureHandling.STOP_ON_FAILURE)

    Integer createStatus = 0
    for (int attempt = 0; attempt < 20 && createStatus == 0; attempt++) {
        WebUI.delay(1)
        Object rawStatus = WebUI.executeJavaScript('return window.__katalonCategoryCreateStatus || 0;', [])
        createStatus = rawStatus == null ? 0 : Integer.parseInt(rawStatus.toString())
    }
    WebUI.verifyEqual(createStatus, 201, 'Strategy category create request must return HTTP 201', FailureHandling.STOP_ON_FAILURE)

    WebUI.refresh()
    WebUI.waitForElementVisible(findTestObject('Admin Categories Page/table_CategoryList'), 30)
    WebUI.verifyTextPresent(categoryName, false, FailureHandling.STOP_ON_FAILURE)
    WebUI.comment("Created and reloaded strategy category: ${categoryName}")
} finally {
    WebUI.closeBrowser()
}
