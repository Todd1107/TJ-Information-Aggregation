package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.web.SchoolWebPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolWebPolicyTest {
    @Test fun onlyExactHttpsSchoolHostsAreNavigable() {
        assertTrue(SchoolWebPolicy.isAllowedNavigation("https://1.tongji.edu.cn/GraduateStudentTimeTable"))
        assertTrue(SchoolWebPolicy.isAllowedNavigation("https://iam.tongji.edu.cn/idp/authcenter/ActionAuthChain"))
        assertTrue(SchoolWebPolicy.isAllowedNavigation("https://1.tongji.edu.cn:443/StuExamEnquiries"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("http://1.tongji.edu.cn/GraduateStudentTimeTable"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("https://evil.tongji.edu.cn/GraduateStudentTimeTable"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("https://1.tongji.edu.cn.evil.example/"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("https://user@1.tongji.edu.cn/GraduateStudentTimeTable"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("https://1.tongji.edu.cn:8443/GraduateStudentTimeTable"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("file:///data/data/secret"))
        assertFalse(SchoolWebPolicy.isAllowedNavigation("javascript:alert(1)"))
    }

    @Test fun upgradesHttpRedirectsOnlyForConfiguredSchoolHosts() {
        assertEquals(
            "https://iam.tongji.edu.cn/idp/authcenter?service=a%2Fb",
            SchoolWebPolicy.upgradeSchoolRedirect("http://iam.tongji.edu.cn:80/idp/authcenter?service=a%2Fb"),
        )
        assertEquals(null, SchoolWebPolicy.upgradeSchoolRedirect("http://iam.tongji.edu.cn.example/"))
        assertEquals(null, SchoolWebPolicy.upgradeSchoolRedirect("http://iam.tongji.edu.cn:8080/"))
        assertEquals(null, SchoolWebPolicy.upgradeSchoolRedirect("http://user@iam.tongji.edu.cn/"))
        assertEquals(
            "https://1.tongji.edu.cn/api/ssoservice/system/loginIn?value=a%2Fb",
            SchoolWebPolicy.upgradeSchoolRedirect(
                "http://1.tongji.edu.cn/api/ssoservice/system/loginIn?value=a%2Fb",
            ),
        )
    }

    @Test fun onlyKnownContentPathsAreExtractable() {
        assertEquals(
            "https://1.tongji.edu.cn/GraduateStudentTimeTable",
            SchoolWebPolicy.normalizedUrl("https://1.tongji.edu.cn:443/GraduateStudentTimeTable?x=1#frag"),
        )
        assertFalse(SchoolWebPolicy.isAllowedExtraction("https://name@1.tongji.edu.cn/StuExamEnquiries"))
        assertTrue(SchoolWebPolicy.isAllowedExtraction("https://1.tongji.edu.cn/StuExamEnquiries?x=1"))
        assertFalse(SchoolWebPolicy.isAllowedExtraction("https://1.tongji.edu.cn/OtherPage"))
        assertFalse(SchoolWebPolicy.isAllowedExtraction("https://iam.tongji.edu.cn/GraduateStudentTimeTable"))
        assertFalse(SchoolWebPolicy.isAllowedExtraction("http://1.tongji.edu.cn/GraduateStudentTimeTable"))
    }
}
