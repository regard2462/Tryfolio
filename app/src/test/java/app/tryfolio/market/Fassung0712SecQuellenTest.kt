package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.PriceAlert
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.Wertglocke
import app.tryfolio.i18n.Sec0712Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.time.LocalDate

// SEC sources of 07.12.2026: full-text alert, 6-K and 20-F, Form 3, holdings from Schedule 13D and 13G, who is buying right now,
// money market funds (OFR, from Form N-MFP) and Form ADV. Responses and documents are real fetches of 07.12.2026 (efts.sec.gov,
// www.sec.gov/Archives, data.financialresearch.gov), where noted shortened to the parts read; "synthetisch" (synthetic) is at the places
// that invent numbers. No network.
class Fassung0712SecQuellenTest {

    private val TAG = 86_400_000L

    // ------------------------------------------------------------ Real responses

    // efts.sec.gov: "going concern" at CoreWeave (CIK 1769628), 01.12.2025 to 07.12.2026
    private val wecker = """{"took":379,"timed_out":false,"_shards":{"total":50,"successful":50,"skipped":0,"failed":0},"hits":{"total":{"value":1,"relation":"eq"},"max_score":1.0873604,"hits":[{"_index":"edgar_file","_id":"0001769628-26-000236:ex101.htm","_score":1.0873604,"_source":{"ciks":["0001769628"],"period_ending":"2026-05-15","file_num":["001-42563"],"display_names":["CoreWeave, Inc.  (CRWV)  (CIK 0001769628)"],"xsl":null,"sequence":"2","root_forms":["8-K"],"file_date":"2026-05-18","biz_states":["NJ"],"sics":["7372"],"form":"8-K","adsh":"0001769628-26-000236","film_num":["26993176"],"biz_locations":["Livingston, NJ"],"file_type":"EX-10.1","file_description":"EX-10.1","inc_states":["DE"],"items":["1.01","2.03","7.01","9.01"]}}]},"aggregations":{"entity_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"CoreWeave, Inc.  (CRWV)  (CIK 0001769628)","doc_count":1}]},"sic_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"7372","doc_count":1}]},"form_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"8-K","doc_count":1}]},"biz_states_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"NJ","doc_count":1}]}},"query":{"_source":{"exclude":["doc_text"]},"query":{"bool":{"must":[{"match_phrase":{"doc_text":"going concern"}}],"must_not":[],"should":[],"filter":[{"terms":{"ciks":["0001769628"]}},{"range":{"file_date":{"gte":"2025-12-01","lte":"2026-12-07"}}}]}},"from":0,"size":100,"aggregations":{"form_filter":{"terms":{"field":"root_forms","size":30}},"entity_filter":{"terms":{"field":"display_names.raw","size":30}},"sic_filter":{"terms":{"field":"sics","size":30}},"biz_states_filter":{"terms":{"field":"biz_states","size":30}}}}}"""

    // efts.sec.gov: 6-K of Taiwan Semiconductor (CIK 1046179), September to December 2026, shortened to two hits
    private val sechsK = """{"took":129,"timed_out":false,"_shards":{"total":50,"successful":50,"skipped":0,"failed":0},"hits":{"total":{"value":12,"relation":"eq"},"max_score":null,"hits":[{"_index":"edgar_file","_id":"0001046179-26-000807:tsm-dividendadjustmentx202.htm","_score":null,"_source":{"ciks":["0001046179"],"period_ending":"2026-11-25","file_num":["001-14700"],"display_names":["TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD  (TSM, TSMWF)  (CIK 0001046179)"],"xsl":null,"sequence":1,"root_forms":["6-K"],"file_date":"2026-11-25","biz_states":[],"sics":["3674"],"form":"6-K","adsh":"0001046179-26-000807","film_num":["261594593"],"biz_locations":["Hsinchu"],"file_type":"6-K","ma_i_individual":null,"file_description":"6-K","inc_states":[],"items":[]},"sort":[1795564800000,"0001046179-26-000807:tsm-dividendadjustmentx202.htm"]},{"_index":"edgar_file","_id":"0001046179-26-000805:tsm-monthend6kx20261125.htm","_score":null,"_source":{"ciks":["0001046179"],"period_ending":"2026-10-31","file_num":["001-14700"],"display_names":["TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD  (TSM, TSMWF)  (CIK 0001046179)"],"xsl":null,"sequence":1,"root_forms":["6-K"],"file_date":"2026-11-25","biz_states":[],"sics":["3674"],"form":"6-K","adsh":"0001046179-26-000805","film_num":["261594568"],"biz_locations":["Hsinchu"],"file_type":"6-K","ma_i_individual":null,"file_description":"6-K","inc_states":[],"items":[]},"sort":[1795564800000,"0001046179-26-000805:tsm-monthend6kx20261125.htm"]}]},"aggregations":{"entity_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD  (TSM, TSMWF)  (CIK 0001046179)","doc_count":12}]},"sic_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"3674","doc_count":12}]},"form_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[{"key":"6-K","doc_count":12}]},"biz_states_filter":{"doc_count_error_upper_bound":0,"sum_other_doc_count":0,"buckets":[]}},"query":{"_source":{"exclude":["doc_text"]},"query":{"bool":{"must":[],"must_not":[],"should":[],"filter":[{"terms":{"root_forms":["6-K"]}},{"terms":{"ciks":["0001046179"]}},{"term":{"sequence":{"value":1}}},{"range":{"file_date":{"gte":"2026-09-01","lte":"2026-12-07"}}}]}},"from":0,"size":100,"aggregations":{"form_filter":{"terms":{"field":"root_forms","size":30}},"entity_filter":{"terms":{"field":"display_names.raw","size":30}},"sic_filter":{"terms":{"field":"sics","size":30}},"biz_states_filter":{"terms":{"field":"biz_states","size":30}}},"sort":[{"file_date":{"order":"desc"}},{"_id":{"order":"desc"}}]}}"""

    // www.sec.gov/Archives: Schedule 13G/A of Nvidia on CoreWeave (0001045810-26-000008)
    private val nvidia13g = """<?xml version="1.0" encoding="UTF-8"?><edgarSubmission xmlns="http://www.sec.gov/edgar/schedule13g" xmlns:com="http://www.sec.gov/edgar/common">
  <!-- Generated by Workiva -->
  <headerData>
    <submissionType>SCHEDULE 13G/A</submissionType>
    <filerInfo>
      <filer>
        <filerCredentials>
          <cik>0001045810</cik>
          <ccc>XXXXXXXX</ccc>
        </filerCredentials>
      </filer>
      <liveTestFlag>LIVE</liveTestFlag>



    </filerInfo>
  </headerData>
  <formData>
    <coverPageHeader>
      <amendmentNo>1</amendmentNo>
      <securitiesClassTitle>Class A common stock, par value ${'$'}0.000005 per share</securitiesClassTitle>
      <eventDateRequiresFilingThisStatement>01/23/2026</eventDateRequiresFilingThisStatement>
      <issuerInfo>
        <issuerCik>0001769628</issuerCik>
        <issuerName>CoreWeave, Inc.</issuerName>
        <issuerCusip>21873S108</issuerCusip>
        <issuerPrincipalExecutiveOfficeAddress>
          <com:street1>290 W Mt. Pleasant Ave.</com:street1>
          <com:street2>Suite 4100</com:street2>
          <com:city>Livingston</com:city>
          <com:stateOrCountry>NJ</com:stateOrCountry>
          <com:zipCode>07039</com:zipCode>
        </issuerPrincipalExecutiveOfficeAddress>
      </issuerInfo>
      <designateRulesPursuantThisScheduleFiled>
        <designateRulePursuantThisScheduleFiled>Rule 13d-1(c)</designateRulePursuantThisScheduleFiled>
      </designateRulesPursuantThisScheduleFiled>
    </coverPageHeader>
    <coverPageHeaderReportingPersonDetails>


      <reportingPersonName>NVIDIA Corporation</reportingPersonName>
      <citizenshipOrOrganization>DE</citizenshipOrOrganization>
      <reportingPersonBeneficiallyOwnedNumberOfShares>
        <soleVotingPower>47213353.00</soleVotingPower>
        <sharedVotingPower>0.00</sharedVotingPower>
        <soleDispositivePower>47213353.00</soleDispositivePower>
        <sharedDispositivePower>0.00</sharedDispositivePower>
      </reportingPersonBeneficiallyOwnedNumberOfShares>
      <reportingPersonBeneficiallyOwnedAggregateNumberOfShares>47213353.00</reportingPersonBeneficiallyOwnedAggregateNumberOfShares>
      <aggregateAmountExcludesCertainSharesFlag>N</aggregateAmountExcludesCertainSharesFlag>
      <classPercent>11.5</classPercent>
      <typeOfReportingPerson>CO</typeOfReportingPerson>
    </coverPageHeaderReportingPersonDetails>
    <items>
      <item1>
        <issuerName>CoreWeave, Inc.</issuerName>
        <issuerPrincipalExecutiveOfficeAddress>290 W Mt. Pleasant Ave., Suite 4100,  Livingston, NJ, 07039</issuerPrincipalExecutiveOfficeAddress>
      </item1>
      <item2>
        <filingPersonName>NVIDIA Corporation</filingPersonName>
        <principalBusinessOfficeOrResidenceAddress>2788 San Tomas Expressway, Santa Clara, California 95051</principalBusinessOfficeOrResidenceAddress>
        <citizenship>Delaware</citizenship>
      </item2>
      <item3>
        <notApplicableFlag>Y</notApplicableFlag>
      </item3>
      <item4>
        <amountBeneficiallyOwned>See Row 9 of cover page for the Reporting Person.</amountBeneficiallyOwned>
        <classPercent>See Row 11 of cover page for the Reporting Person.</classPercent>
        <numberOfSharesPersonHas>
          <solePowerOrDirectToVote>See Row 5 of cover page for the Reporting Person.</solePowerOrDirectToVote>
          <sharedPowerOrDirectToVote>See Row 6 of cover page for the Reporting Person.</sharedPowerOrDirectToVote>
          <solePowerOrDirectToDispose>See Row 7 of cover page for the Reporting Person.</solePowerOrDirectToDispose>
          <sharedPowerOrDirectToDispose>See Row 8 of cover page for the Reporting Person.</sharedPowerOrDirectToDispose>
        </numberOfSharesPersonHas>
      </item4>
      <item5>
        <notApplicableFlag>Y</notApplicableFlag>
        <classOwnership5PercentOrLess>N</classOwnership5PercentOrLess>
      </item5>
      <item6>
        <notApplicableFlag>Y</notApplicableFlag>
      </item6>
      <item7>
        <notApplicableFlag>Y</notApplicableFlag>
      </item7>
      <item8>
        <notApplicableFlag>Y</notApplicableFlag>
      </item8>
      <item9>
        <notApplicableFlag>Y</notApplicableFlag>
      </item9>
      <item10>
        <notApplicableFlag>N</notApplicableFlag>
        <certifications>By signing below I certify that, to the best of my knowledge and belief, the securities referred to above were not acquired and are not held for the purpose of or with the effect of changing or influencing the control of the issuer of the securities and were not acquired and are not held in connection with or as a participant in any transaction having that purpose or effect, other than activities solely in connection with a nomination under ?? 240.14a-11.</certifications>
      </item10>
    </items>
    <signatureInformation>
      <reportingPersonName>NVIDIA Corporation</reportingPersonName>
      <signatureDetails>
        <signature>/s/ Rebecca Peters</signature>
        <title>Rebecca Peters/Vice President, Deputy General Counsel and Assistant Secretary</title>
        <date>01/26/2026</date>
      </signatureDetails>
    </signatureInformation>
  </formData>
</edgarSubmission>
"""

    // www.sec.gov/Archives: Schedule 13D on XCF Global (0002106572-26-000009), shortened to the two reporting persons
    private val xcf13d = """<?xml version="1.0" encoding="UTF-8"?><edgarSubmission xmlns="http://www.sec.gov/edgar/schedule13D" xmlns:com="http://www.sec.gov/edgar/common">
  <schemaVersion>X0202</schemaVersion>
<headerData>
    <submissionType>SCHEDULE 13D/A</submissionType>
    <previousAccessionNumber>0002106572-26-000002</previousAccessionNumber>
    <filerInfo>
      <filer>
        <filerCredentials>
          <cik>0002106572</cik>
          <ccc>XXXXXXXX</ccc>
        </filerCredentials>
      </filer>
      <liveTestFlag>LIVE</liveTestFlag>



    </filerInfo>
  </headerData>
  <formData>
    <coverPageHeader>
      <amendmentNo>5</amendmentNo>
      <securitiesClassTitle>Class A Common Stock</securitiesClassTitle>
      <dateOfEvent>12/06/2026</dateOfEvent>
      <previouslyFiledFlag>false</previouslyFiledFlag>
      <issuerInfo>
        <issuerCIK>0002019793</issuerCIK>
        <issuerCusips>
          <issuerCusipNumber>98400U103</issuerCusipNumber>
          <issuerCusipNumber/>
        </issuerCusips>
        <issuerName>XCF Global, Inc.</issuerName>
        <address>
          <com:street1>3040 POST OAK BLVD.</com:street1>
          <com:street2>3040 POST OAK BLVD.</com:street2>
          <com:city>HOUSTON</com:city>
          <com:stateOrCountry>TX</com:stateOrCountry>
          <com:zipCode>77056</com:zipCode>
        </address>
      </issuerInfo>
      <authorizedPersons>
        <notificationInfo>
          <personName>Samuel E. Whitley</personName>
          <personPhoneNum>2812060434</personPhoneNum>
          <personAddress>
            <com:street1>24285 Katy Freeway</com:street1>
            <com:street2>Suite 300</com:street2>
            <com:city>Katy</com:city>
            <com:stateOrCountry>TX</com:stateOrCountry>
            <com:zipCode>77494</com:zipCode>
          </personAddress>
        </notificationInfo>
      </authorizedPersons>
    </coverPageHeader>
    <reportingPersons>
      <reportingPersonInfo>
        <reportingPersonCIK>0002106572</reportingPersonCIK>
        <reportingPersonNoCIK>N</reportingPersonNoCIK>
        <reportingPersonName>EEME Energy SPV I, LLC</reportingPersonName>
        <fundType>WC</fundType>
        <fundType>SC</fundType>
        <legalProceedings>N</legalProceedings>
        <citizenshipOrOrganization>X1</citizenshipOrOrganization>
        <soleVotingPower>230232879.60</soleVotingPower>
        <sharedVotingPower>0.00</sharedVotingPower>
        <soleDispositivePower>230232879.60</soleDispositivePower>
        <sharedDispositivePower>0.00</sharedDispositivePower>
        <aggregateAmountOwned>230232879.60</aggregateAmountOwned>
        <isAggregateExcludeShares>N</isAggregateExcludeShares>
        <percentOfClass>38.2</percentOfClass>
        <typeOfReportingPerson>OO</typeOfReportingPerson>
      </reportingPersonInfo>
      <reportingPersonInfo>
        <reportingPersonNoCIK>Y</reportingPersonNoCIK>
        <reportingPersonName>Majique Ladnier</reportingPersonName>
        <fundType>AF</fundType>
        <fundType>SC</fundType>
        <legalProceedings>N</legalProceedings>
        <citizenshipOrOrganization>X1</citizenshipOrOrganization>
        <soleVotingPower>271899977.60</soleVotingPower>
        <sharedVotingPower>0.00</sharedVotingPower>
        <soleDispositivePower>271899977.60</soleDispositivePower>
        <sharedDispositivePower>0.00</sharedDispositivePower>
        <aggregateAmountOwned>271899977.60</aggregateAmountOwned>
        <isAggregateExcludeShares>N</isAggregateExcludeShares>
        <percentOfClass>45.1</percentOfClass>
        <typeOfReportingPerson>IN</typeOfReportingPerson>
      </reportingPersonInfo>
    </reportingPersons>
</reportingPersons></formData></edgarSubmission>"""

    // www.sec.gov/Archives: Form 3 at Taiwan Semiconductor (0001046179-26-000300)
    private val form3 = """<?xml version="1.0"?>
<ownershipDocument>

    <schemaVersion>X0607</schemaVersion>

    <documentType>3</documentType>

    <periodOfReport>2026-06-01</periodOfReport>

    <noSecuritiesOwned>0</noSecuritiesOwned>

    <issuer>
        <issuerCik>0001046179</issuerCik>
        <issuerName>TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD</issuerName>
        <issuerTradingSymbol>TSM</issuerTradingSymbol>
        <issuerForeignTradingSymbol>2330.TW</issuerForeignTradingSymbol>
    </issuer>

    <reportingOwner>
        <reportingOwnerId>
            <rptOwnerCik>0002135942</rptOwnerCik>
            <rptOwnerName>Lu Chin-Sheng</rptOwnerName>
        </reportingOwnerId>
        <reportingOwnerAddress>
            <rptOwnerNonUSAddressFlag>true</rptOwnerNonUSAddressFlag>
            <rptOwnerStreet1>NO. 8, LI-HSIN ROAD 6</rptOwnerStreet1>
            <rptOwnerStreet2>HSINCHU SCIENCE PARK</rptOwnerStreet2>
            <rptOwnerCity>HSINCHU</rptOwnerCity>
            <rptOwnerNonUSStateTerritory>TAIWAN</rptOwnerNonUSStateTerritory>
            <rptOwnerCountry>F5</rptOwnerCountry>
            <rptOwnerZipCode>300096</rptOwnerZipCode>
            <rptOwnerStateDescription>TAIWAN</rptOwnerStateDescription>
        </reportingOwnerAddress>
        <reportingOwnerRelationship>
            <isDirector>0</isDirector>
            <isOfficer>1</isOfficer>
            <isTenPercentOwner>0</isTenPercentOwner>
            <isOther>0</isOther>
            <officerTitle>VP</officerTitle>
        </reportingOwnerRelationship>
    </reportingOwner>

    <nonDerivativeTable>
        <nonDerivativeHolding>
            <securityTitle>
                <value>Common Shares (2330.TW)</value>
            </securityTitle>
            <postTransactionAmounts>
                <sharesOwnedFollowingTransaction>
                    <value>50967</value>
                </sharesOwnedFollowingTransaction>
            </postTransactionAmounts>
            <ownershipNature>
                <directOrIndirectOwnership>
                    <value>D</value>
                </directOrIndirectOwnership>
            </ownershipNature>
        </nonDerivativeHolding>
        <nonDerivativeHolding>
            <securityTitle>
                <value>Common Shares (2330.TW)</value>
            </securityTitle>
            <postTransactionAmounts>
                <sharesOwnedFollowingTransaction>
                    <value>3000</value>
                </sharesOwnedFollowingTransaction>
            </postTransactionAmounts>
            <ownershipNature>
                <directOrIndirectOwnership>
                    <value>I</value>
                </directOrIndirectOwnership>
                <natureOfOwnership>
                    <value>By Spouse</value>
                </natureOfOwnership>
            </ownershipNature>
        </nonDerivativeHolding>
    </nonDerivativeTable>

    <derivativeTable></derivativeTable>

    <footnotes></footnotes>

    <remarks>Exhibit 24 - Power of Attorney</remarks>

    <ownerSignature>
        <signatureName>/s/ Jen-Chau Huang, as attorney-in-fact</signatureName>
        <signatureDate>2026-06-01</signatureDate>
    </ownerSignature>
</ownershipDocument>
"""

    // data.financialresearch.gov: monthly series of the OFR on money market funds, from 01.08.2026
    private val ofr = """{"MMF-MMF_TOT-M": {"timeseries": {"aggregation": [["2026-08-31", 8530632404785.21], ["2026-09-30", 8396822287018.74], ["2026-10-31", 8473378242355.38]]}, "metadata": {"mnemonic": "MMF-MMF_TOT-M", "description": {"vintage_approach": "Monthly Revisions - Complete Series", "vintage": "Monthly Revisions - Complete Series", "notes": "", "name": "Money Market Mutual Fund Investments: Total", "subsetting": "None", "subtype": "Outstanding Volume", "description": "Money market fund investments in all securities"}, "schedule": {"observation_period": "Single Day", "seasonal_adjustment": "None", "observation_frequency": "Monthly", "start_date": "2010-11-30", "last_update": "2026-11-13 20:25:18"}, "rights": {"description": ""}, "parents": [], "release": {"long_name": "OFR U.S. Money Market Fund Data Release", "href": "/short-term-funding-monitor/datasets/mmf/", "frequency": "Monthly", "short_name": "U.S. Money Market Funds"}, "children": [{"instrument": ["MMF-MMF_T_TOT-M", "MMF-MMF_AG_TOT-M", "MMF-MMF_BRA_TOT-M", "MMF-MMF_RP_TOT-M", "MMF-MMF_OA_TOT-M"]}], "unit": {"display_magnitude": 0, "magnitude": 0, "type": "Volume", "name": "USD", "precision": 2}}}, "MMF-MMF_RP_TOT-M": {"timeseries": {"aggregation": [["2026-08-31", 2832193657532.53], ["2026-09-30", 2871494678859.44], ["2026-10-31", 2789414202784.37]]}, "metadata": {"mnemonic": "MMF-MMF_RP_TOT-M", "description": {"vintage_approach": "Monthly Revisions - Complete Series", "vintage": "Monthly Revisions - Complete Series", "notes": "", "name": "Money Market Mutual Fund Investments in Repurchase Agreements", "subsetting": "None", "subtype": "Outstanding Volume", "description": "Money market funds' outstanding volume in all repurchase agreements"}, "schedule": {"observation_period": "Single Day", "seasonal_adjustment": "None", "observation_frequency": "Monthly", "start_date": "2010-11-30", "last_update": "2026-11-13 20:08:12"}, "rights": {"description": ""}, "parents": ["MMF-MMF_TOT-M"], "release": {"long_name": "OFR U.S. Money Market Fund Data Release", "href": "/short-term-funding-monitor/datasets/mmf/", "frequency": "Monthly", "short_name": "U.S. Money Market Funds"}, "children": [{"collateral": ["MMF-MMF_RP_T_TOT-M", "MMF-MMF_RP_AG_TOT-M", "MMF-MMF_RP_OA_TOT-M"]}, {"tenor": ["MMF-MMF_RP_OO-M", "MMF-MMF_RP_LE30-M", "MMF-MMF_RP_G30-M"]}, {"collateral_and_tenor": ["MMF-MMF_RP_T_OO-M", "MMF-MMF_RP_AG_OO-M", "MMF-MMF_RP_OA_OO-M", "MMF-MMF_RP_T_LE30-M", "MMF-MMF_RP_AG_LE30-M", "MMF-MMF_RP_OA_LE30-M", "MMF-MMF_RP_T_G30-M", "MMF-MMF_RP_AG_G30-M", "MMF-MMF_RP_OA_G30-M"]}, {"counterparty": ["MMF-MMF_RP_wFICC-M", "MMF-MMF_RP_wFR-M", "MMF-MMF_RP_wDFI-M", "MMF-MMF_RP_wFFI-M", "MMF-MMF_RP_wOCP-M"]}], "unit": {"display_magnitude": 0, "magnitude": 0, "type": "Volume", "name": "USD", "precision": 2}}}, "MMF-MMF_T_TOT-M": {"timeseries": {"aggregation": [["2026-08-31", 3696648975461.77], ["2026-09-30", 3483973546108.55], ["2026-10-31", 3620456613944.79]]}, "metadata": {"mnemonic": "MMF-MMF_T_TOT-M", "description": {"vintage_approach": "Monthly Revisions - Complete Series", "vintage": "Monthly Revisions - Complete Series", "notes": "", "name": "Money Market Mutual Fund Investments in U.S. Treasury Securities", "subsetting": "Assets", "subtype": "Outstanding Volume", "description": "Money market fund investments in U.S. Treasury securities"}, "schedule": {"observation_period": "Single Day", "seasonal_adjustment": "None", "observation_frequency": "Monthly", "start_date": "2010-11-30", "last_update": "2026-11-13 20:26:28"}, "rights": {"description": ""}, "parents": ["MMF-MMF_TOT-M"], "release": {"long_name": "OFR U.S. Money Market Fund Data Release", "href": "/short-term-funding-monitor/datasets/mmf/", "frequency": "Monthly", "short_name": "U.S. Money Market Funds"}, "children": [], "unit": {"display_magnitude": 0, "magnitude": 0, "type": "Volume", "name": "USD", "precision": 2}}}, "MMF-MMF_RP_T_TOT-M": {"timeseries": {"aggregation": [["2026-08-31", 1694927373270.5], ["2026-09-30", 1714824207350.16], ["2026-10-31", 1687742369797.56]]}, "metadata": {"mnemonic": "MMF-MMF_RP_T_TOT-M", "description": {"vintage_approach": "Monthly Revisions - Complete Series", "vintage": "Monthly Revisions - Complete Series", "notes": "", "name": "Money Market Mutual Fund Investments in Repurchase Agreements Backed by U.S. Treasury Securities: Total", "subsetting": "Collateral", "subtype": "Outstanding Volume", "description": "Money market funds' outstanding volume of all repurchase agreements secured by U.S. Treasuries"}, "schedule": {"observation_period": "Single Day", "seasonal_adjustment": "None", "observation_frequency": "Monthly", "start_date": "2010-11-30", "last_update": "2026-11-13 20:12:57"}, "rights": {"description": ""}, "parents": ["MMF-MMF_RP_TOT-M"], "release": {"long_name": "OFR U.S. Money Market Fund Data Release", "href": "/short-term-funding-monitor/datasets/mmf/", "frequency": "Monthly", "short_name": "U.S. Money Market Funds"}, "children": [{"tenor": ["MMF-MMF_RP_T_OO-M", "MMF-MMF_RP_T_LE30-M", "MMF-MMF_RP_T_G30-M"]}], "unit": {"display_magnitude": 0, "magnitude": 0, "type": "Volume", "name": "USD", "precision": 2}}}}"""

    // ------------------------------------------------------------ Full-text alert

    private fun alarmFor(art: String, angelegt: String, merk: String = "", geprueft: Long = 0L) = PriceAlert(
        "a1", "CRWV", "CoreWeave", 0.0, true, createdAt = LocalDate.parse(angelegt).toEpochDay() * TAG, art = art, merk = merk, gemeldetAm = geprueft,
    )

    @Test
    fun keywordIsCleanedAndMappedToType() {
        assertEquals("FT:going concern", Volltextwecker.kindFor("  Going   Concern "))
        assertEquals("FT:material weakness", Volltextwecker.kindFor("\"material weakness\""))
        assertNull(Volltextwecker.kindFor("ab"))
        assertNull(Volltextwecker.kindFor("x".repeat(Volltextwecker.MAX_LAENGE + 1)))
        assertTrue(Volltextwecker.isKindAlert("FT:restatement"))
        assertFalse(Volltextwecker.isKindAlert("FT:"))
        assertFalse(Volltextwecker.isKindAlert("SMA50"))
        assertFalse(Volltextwecker.isKindAlert("REGEL:KREUZ:1:2:3"))
        assertEquals("restatement", Volltextwecker.wordFor("FT:restatement"))
        assertNull(Volltextwecker.wordFor("ACHTK"))
    }

    @Test
    fun keywordsOfStockFromAlerts() {
        val l = listOf(alarmFor("FT:restatement", "2026-12-01"), alarmFor("FT:going concern", "2026-12-01"), alarmFor("ACHTK", "2026-12-01"), alarmFor("FT:going concern", "2026-12-02"))
        assertEquals(listOf("going concern", "restatement"), Volltextwecker.wordTokens(l, "CRWV"))
        assertTrue(Volltextwecker.wordTokens(l, "NVDA").isEmpty())
    }

    @Test
    fun urlWithPhraseIdAndPeriod() {
        assertEquals(
            "https://efts.sec.gov/LATEST/search-index?q=%22going+concern%22&ciks=0001769628&dateRange=custom&startdt=2026-01-01&enddt=2026-12-07",
            Volltextwecker.addressFrom("1769628", "going concern", "2026-01-01", "2026-12-07"),
        )
    }

    @Test
    fun hitsFromRealResponse() {
        val t = Volltextwecker.matchFor(wecker)
        assertEquals(1, t.size)
        assertEquals("0001769628-26-000236", t[0].adsh)
        assertEquals("2026-05-18", t[0].tag)
        assertEquals("8-K", t[0].form)
        assertEquals("ex101.htm", t[0].datei)
        assertEquals("2026-05-18|0001769628-26-000236", t[0].schluessel)
    }

    @Test
    fun oneHitPerFilingWithoutInsiderForms() {
        // synthetic: three documents of one submission, one Form 4 and one Schedule 13G
        fun h(id: String, form: String, tag: String) = """{"_id":"$id","_source":{"adsh":"${id.substringBefore(':')}","file_date":"$tag","form":"$form","root_forms":["$form"]}}"""
        val text = """{"hits":{"hits":[${h("0000000001-26-000001:a.htm", "10-K", "2026-11-02")},${h("0000000001-26-000001:ex1.htm", "10-K", "2026-11-02")},${h("0000000001-26-000001:ex2.htm", "10-K", "2026-11-02")},${h("0000000002-26-000005:x.xml", "4", "2026-11-03")},${h("0000000003-26-000009:p.xml", "SCHEDULE 13G/A", "2026-11-04")},${h("0000000004-26-000003:b.htm", "8-K", "2026-11-20")}]}}"""
        val t = Volltextwecker.matchFor(text)
        assertEquals(listOf("0000000004-26-000003", "0000000001-26-000001"), t.map { it.adsh })
    }

    @Test
    fun oldHitBeforeCreationDoesNotNotify() {
        val t = Volltextwecker.matchFor(wecker)
        val e = Volltextwecker.verify(alarmFor("FT:going concern", "2026-12-01"), t, 20_000L)
        assertFalse(e.gemeldet)
        assertEquals(20_000L, e.neu.gemeldetAm)
        assertEquals("", e.neu.merk)
    }

    @Test
    fun newHitNotifiesOnceWithText() {
        val t = Volltextwecker.matchFor(wecker)
        val e = Volltextwecker.verify(alarmFor("FT:going concern", "2026-05-01"), t, 20_000L)
        assertTrue(e.gemeldet)
        assertEquals(Volltextwecker.TAG, e.tag)
        assertEquals("2026-05-18|0001769628-26-000236", e.neu.merk)
        assertEquals(1.0, e.extra, 0.0)
        assertTrue(e.text, e.text.contains("going concern") && e.text.contains("8-K"))
        // the same hit the next day: nothing more
        val z = Volltextwecker.verify(e.neu, t, 20_001L)
        assertFalse(z.gemeldet)
        assertEquals(20_001L, z.neu.gemeldetAm)
        assertEquals(e.neu.merk, z.neu.merk)
    }

    @Test
    fun alertUnchangedWithoutQuery() {
        val a = alarmFor("FT:going concern", "2026-05-01")
        val e = Volltextwecker.verify(a, null, 20_000L)
        assertFalse(e.gemeldet)
        assertEquals(a, e.neu)
        // queried without hits (also on an error): the day of the check applies
        assertEquals(20_000L, Volltextwecker.verify(a, emptyList(), 20_000L).neu.gemeldetAm)
    }

    @Test
    fun queryStartsOnDayOfLastNotification() {
        assertEquals("2026-05-18", Volltextwecker.fromDay(alarmFor("FT:x y z", "2026-01-01", merk = "2026-05-18|0001769628-26-000236")))
        assertEquals("2026-01-01", Volltextwecker.fromDay(alarmFor("FT:x y z", "2026-01-01")))
    }

    @Test
    fun alertTypesRouteKeywordAlertsToAlarm() {
        val d = Alarmarten.Daten(
            kurs = 1.0, volumen = 0.0, schnitt50 = null, normalVolumen = null, exTag = null, insider = emptyList(), heute = 20_000L, land = "US", aktuell = true,
            volltext = Volltextwecker.matchFor(wecker),
        )
        val e = Alarmarten.verify(alarmFor("FT:going concern", "2026-05-01"), d)
        assertTrue(e.gemeldet)
        assertEquals("ALERT_NEWS", e.tag)
        assertTrue(Alarmarten.TEXT_TAGS.contains(e.tag))
    }

    @Test
    fun keywordAlertsShownInBellUnderWarnings() {
        val moeglich = Wertglocke.isRulePossible(AssetType.STOCK, true, null)
        val sichtbar = Wertglocke.isShown(moeglich, setOf("FT:going concern", "ACHTK"))
        val warn = sichtbar.first { it.gruppe == Wertglocke.Gruppe.WARNZEICHEN }
        assertTrue(warn.arten.toString(), "FT:going concern" in warn.arten && "ACHTK" in warn.arten)
        // "All" does not switch keywords along
        assertFalse("FT:going concern" in Wertglocke.kindsForAll(sichtbar))
        assertTrue("ACHTK" in Wertglocke.kindsForAll(sichtbar))
        assertTrue(Wertglocke.areAllOn(sichtbar, setOf("ACHTK")).not())
        assertEquals("Keyword “going concern”", Sec0712Texte.text(false, "ft.art", "going concern"))
        assertEquals("Stichwort „going concern“", Sec0712Texte.text(true, "ft.art", "going concern"))
    }

    // ------------------------------------------------------------ 6-K and 20-F

    private val tsmBoard = "TSMC Board of Directors Meeting Resolutions HSINCHU, Taiwan, R.O.C., Nov. 10, 2026 The TSMC (TWSE: 2330, NYSE: TSM) Board of Directors today held a meeting, which passed the following resolutions: 1. Approved the 2026 third quarter Business Report and Financial Statements. Third quarter consolidated revenue was NT\$1,494.24 billion and net income was NT\$763.06 billion, with diluted earnings per share of NT\$29.43. 2. Approved the distribution of a NT\$9.0 per share cash dividend for the third quarter of 2026. 5. Approved the investments in (1) Anthropic, PBC at its per share initial public offering price in an amount not to exceed US\$500 million to acquire Anthropic's common shares; and (2) OpenAI Group PBC in an amount not to exceed US\$500 million to acquire OpenAI's preferred stock."

    @Test
    fun classificationByPhrases() {
        // real text: resolutions of TSMC's board (6-K of 10.11.2026), names a dividend and an issue price, no warning phrase
        assertTrue(AuslandStrom.kindsOf(tsmBoard).isEmpty())
        // synthetic
        assertEquals(setOf(AuslandStrom.Art.ZWEIFEL), AuslandStrom.kindsOf("There is substantial doubt about the Company's ability to continue."))
        assertEquals(
            setOf(AuslandStrom.Art.NOTIERUNG, AuslandStrom.Art.ZUSAMMENLEGUNG),
            AuslandStrom.kindsOf("Nasdaq notified the Company of a minimum bid price deficiency. The board approved a reverse share split of the ordinary shares."),
        )
        assertEquals(setOf(AuslandStrom.Art.KAPITAL), AuslandStrom.kindsOf("The Company announced a registered direct offering."))
        assertEquals(setOf(AuslandStrom.Art.KORREKTUR), AuslandStrom.kindsOf("The audit committee concluded that a non-reliance on previously issued financial statements applies."))
    }

    @Test
    fun searchQueryNamesFormsPhrasesAndId() {
        val u = AuslandStrom.addressFrom("1046179", "2026-06-10", "2026-12-07")
        assertTrue(u, u.startsWith("https://efts.sec.gov/LATEST/search-index?q=%22going+concern%22+OR+%22substantial+doubt%22+OR"))
        assertTrue(u, u.contains("&forms=6-K%2C20-F%2C40-F&ciks=0001046179&dateRange=custom&startdt=2026-06-10&enddt=2026-12-07"))
    }

    @Test
    fun realHitListOfSixK() {
        val t = Volltextwecker.matchFor(sechsK)
        assertEquals(2, t.size)
        assertEquals("0001046179-26-000807", t[0].adsh)
        assertEquals("6-K", t[0].form)
        assertEquals("tsm-dividendadjustmentx202.htm", t[0].datei)
    }

    @Test
    fun newHitsOfLastHalfYearAreToRead() {
        val t = Volltextwecker.matchFor(sechsK)
        val heute = LocalDate.of(2026, 12, 7)
        assertEquals(2, AuslandStrom.hitsToRead(t, emptySet(), heute, 5).size)
        assertEquals(listOf("0001046179-26-000805"), AuslandStrom.hitsToRead(t, setOf("0001046179-26-000807"), heute, 5).map { it.adsh })
        assertEquals(1, AuslandStrom.hitsToRead(t, emptySet(), heute, 1).size)
        // older than 180 days
        assertTrue(AuslandStrom.hitsToRead(t, emptySet(), LocalDate.of(2027, 6, 1), 5).isEmpty())
    }

    @Test
    fun rowsOnlyWithTypesSevereFirstMarked() {
        val heute = LocalDate.of(2026, 12, 7)
        val l = listOf(
            AuslandStrom.Eintrag("a-1", "6-K", "2026-11-25", "x.htm", emptyList()),
            AuslandStrom.Eintrag("a-2", "6-K", "2026-11-10", "y.htm", listOf("KAPITAL", "ZWEIFEL")),
            AuslandStrom.Eintrag("a-3", "20-F", "2026-09-10", "z.htm", listOf("ZUSAMMENLEGUNG")),
            AuslandStrom.Eintrag("a-4", "6-K", "2025-12-10", "w.htm", listOf("ZWEIFEL")),
        )
        val z = AuslandStrom.linesFor(l, heute)
        assertEquals(listOf("a-2", "a-3"), z.map { it.accession })
        assertTrue(AuslandStrom.isSevere(z[0]))
        assertFalse(AuslandStrom.isSevere(z[1]))
        assertEquals(listOf(AuslandStrom.Art.ZWEIFEL, AuslandStrom.Art.KAPITAL), AuslandStrom.kindsOfEntry(z[0]))
    }

    // ------------------------------------------------------------ Form 3 and holdings

    @Test
    fun form3ReadsFilerRoleAndDirectShares() {
        val l = SecErst.parseForm3(form3, "0001046179-26-000300", "2026-06-01")
        assertEquals(1, l.size)
        val e = l[0]
        assertEquals("Chin-Sheng Lu", e.p)
        assertEquals("2135942", e.cik)
        assertEquals("F", e.rolle)
        assertEquals("VP", e.titel)
        assertEquals("2026-06-01", e.tag)
        // 50,967 held directly, 3,000 via the spouse (indirect) do not count
        assertEquals(50_967.0, e.n, 0.0)
        assertFalse(e.firma)
    }

    @Test
    fun form3FromIssuerList() {
        val liste = """{"filings":{"recent":{"accessionNumber":["0001046179-26-000807","0001046179-26-000300","0002152188-26-000007","0001046179-25-000500"],"filingDate":["2026-11-25","2026-06-01","2026-10-13","2025-05-02"],"form":["6-K","3","4/A","3/A"],"primaryDocument":["tsm-dividendadjustmentx202.htm","xslF345X06/wk-form3_1780314019.xml","xslF345X06/wk-form4a_1791925767.xml","xslF345X06/x.xml"]}}}"""
        val e = SecFormen.listEntries(liste)
        assertEquals(listOf("0001046179-26-000300"), e.map { it.accession })
        assertEquals("3", e[0].form)
        assertEquals("wk-form3_1780314019.xml", e[0].datei)
    }

    @Test
    fun personsRecognizedDespiteOtherNameFormat() {
        assertEquals(SecErst.personKey("Lu Chin-Sheng"), SecErst.personKey("Chin-Sheng Lu"))
        assertEquals(SecErst.personKey("Smith John A. Jr."), SecErst.personKey("John A. Smith"))
        val stand = SecFormen.Stand(erst = SecErst.parseForm3(form3, "0001046179-26-000300", "2026-06-01"))
        assertNotNull(SecErst.firstFilingForPerson(stand, "Chin-Sheng Lu", "2026-01-01"))
        assertNotNull(SecErst.firstFilingForPerson(stand, "Lu Chin-Sheng", "2026-01-01"))
        assertNull(SecErst.firstFilingForPerson(stand, "Jen-Chau Huang", "2026-01-01"))
        // before the start of the period
        assertNull(SecErst.firstFilingForPerson(stand, "Chin-Sheng Lu", "2026-06-02"))
        assertEquals(1, SecErst.newEntries(stand, "2026-05-01").size)
        assertTrue(SecErst.newEntries(stand, "2026-07-01").isEmpty())
        assertTrue(SecErst.newEntries(null, "2026-01-01").isEmpty())
    }

    @Test
    fun schedule13gWithIssuerAndCompanyStake() {
        val h = SecFormen.readSchedule13(nvidia13g, "SCHEDULE 13G/A", "0001045810-26-000008", "2026-01-26")
        assertEquals(1, h.size)
        assertEquals("NVIDIA Corporation", h[0].name)
        assertEquals(11.5, h[0].anteil, 0.0)
        assertEquals(47_213_353.0, h[0].n, 0.0)
        assertEquals("CoreWeave, Inc.", h[0].emittent)
        assertEquals("1769628", h[0].emittentCik)
        assertFalse(h[0].aktiv)
        // Nvidia's list of filings contains this filing; a stake in Nvidia itself and a stranger are dropped
        val stand = SecFormen.Stand(halter = h + listOf(
            SecFormen.Halter("x-1", "NVIDIA Corporation", 2.0, 1.0, false, false, "", "2026-01-01", "NVIDIA CORP", "1045810"),
            SecFormen.Halter("x-2", "Vanguard Group Inc", 9.0, 1.0, false, false, "", "2026-01-01", "NVIDIA CORP", "1045810"),
            SecFormen.Halter("x-3", "NVIDIA Corporation", 3.0, 1.0, false, false, "", "2025-01-01", "Arm Holdings plc", "-"),
        ))
        val b = SecErst.shareholdingLinks(stand, "NVIDIA Corp", "0001045810")
        assertEquals(1, b.size)
        assertEquals("CoreWeave, Inc.", b[0].emittent)
        assertEquals(11.5, b[0].anteil, 0.0)
        assertEquals("0001045810-26-000008", b[0].accession)
        assertTrue(SecErst.shareholdingLinks(null, "NVIDIA Corp", "1045810").isEmpty())
    }

    @Test
    fun schedule13dReadsIssuerAndActivistFiling() {
        val h = SecFormen.readSchedule13(xcf13d, "SCHEDULE 13D", "0002106572-26-000009", "2026-12-07")
        assertEquals(2, h.size)
        assertTrue(h.all { it.aktiv })
        assertEquals("XCF Global, Inc.", h[0].emittent)
        assertEquals("2019793", h[0].emittentCik)
        assertEquals(38.2, h[0].anteil, 0.0)
        assertEquals("Majique Ladnier", h[1].name)
        assertEquals(45.1, h[1].anteil, 0.0)
    }

    private fun businessOf(a: String, person: String, kauf: Boolean, wert: Double, tag: String) =
        SecInsider.Geschaeft(a = a, k = "XCFG", e = "XCF Global", p = person, kauf = kauf, d = tag, f = tag, n = 100.0, preis = wert / 100.0, wert = wert)

    @Test
    fun whoIsBuyingNow() {
        // synthetic: insider buys and sales, plus the 13D from the real document
        val g = listOf(
            businessOf("1", "Anna Beispiel", true, 1_200_000.0, "2026-11-20"),
            businessOf("2", "Anna Beispiel", true, 300_000.0, "2026-11-25"),
            businessOf("3", "Bernd Muster", true, 50_000.0, "2026-12-01"),
            businessOf("4", "Carla Probe", false, 900_000.0, "2026-12-02"),
            businessOf("5", "Dirk Alt", true, 80_000.0, "2026-05-02"),
            businessOf("6", "Eva Null", true, 0.0, "2026-12-03"),
        )
        val h = SecFormen.readSchedule13(xcf13d, "SCHEDULE 13D", "0002106572-26-000009", "2026-12-07") +
            SecFormen.Halter("p-1", "Passive Fonds AG", 5.5, 1.0, false, false, "", "2026-12-01") +
            SecFormen.Halter("a-1", "Alter Aktivist", 7.0, 1.0, true, false, "", "2026-01-01")
        val z = SecErst.topBuyers(g, h, "XCF Global, Inc.", "2026-09-08")
        assertEquals(listOf("Anna Beispiel", "Bernd Muster"), z.insider.map { it.name })
        assertEquals(1_500_000.0, z.insider[0].wert, 0.0)
        assertEquals(listOf("Majique Ladnier", "EEME Energy SPV I, LLC").sortedBy { it }, z.aktiv.map { it.name }.sortedBy { it })
        assertEquals(45.1, z.aktiv[0].anteil, 0.0)
        assertFalse(z.leer)
        assertTrue(SecErst.topBuyers(emptyList(), emptyList(), "", "2026-09-08").leer)
        // the company itself is not an activist of its own stock
        assertTrue(SecErst.topBuyers(emptyList(), h, "EEME Energy SPV I, LLC", "2026-09-08").aktiv.none { it.name.startsWith("EEME") })
    }

    // ------------------------------------------------------------ Money market funds

    @Test
    fun moneyMarketFundsFromOfrMonthlySeries() {
        val s = Geldmarktfonds.readFrom(ofr)!!
        assertEquals("2026-10-31", s.datum)
        assertEquals(8473.378, s.gesamtMrd, 0.001)
        assertEquals(2789.414, s.repoMrd, 0.001)
        assertEquals(3620.457, s.treasuryMrd, 0.001)
        assertEquals(8396.822, s.vorMrd!!, 0.001)
        assertEquals(76.556, s.aenderungMrd!!, 0.001)
        assertEquals(32.92, s.repoAnteil, 0.01)
        assertEquals(42.73, s.treasuryAnteil, 0.01)
        assertEquals(
            "https://data.financialresearch.gov/v1/series/multifull?mnemonics=MMF-MMF_TOT-M,MMF-MMF_RP_TOT-M,MMF-MMF_T_TOT-M&start_date=2026-08-01",
            Geldmarktfonds.addressFrom("2026-08-01"),
        )
    }

    @Test
    fun moneyMarketFundsWithoutConsistentSeriesGiveNothing() {
        assertNull(Geldmarktfonds.readFrom("{}"))
        assertNull(Geldmarktfonds.readFrom("kein json"))
        // synthetic: repo and Treasuries together larger than total assets
        val falsch = """{"MMF-MMF_TOT-M":{"timeseries":{"aggregation":[["2026-10-31",1000.0e9]]}},"MMF-MMF_RP_TOT-M":{"timeseries":{"aggregation":[["2026-10-31",700.0e9]]}},"MMF-MMF_T_TOT-M":{"timeseries":{"aggregation":[["2026-10-31",500.0e9]]}}}"""
        assertNull(Geldmarktfonds.readFrom(falsch))
        // the latest month that all three series have
        val teil = """{"MMF-MMF_TOT-M":{"timeseries":{"aggregation":[["2026-09-30",1000.0e9],["2026-10-31",1100.0e9]]}},"MMF-MMF_RP_TOT-M":{"timeseries":{"aggregation":[["2026-09-30",300.0e9]]}},"MMF-MMF_T_TOT-M":{"timeseries":{"aggregation":[["2026-09-30",400.0e9]]}}}"""
        val s = Geldmarktfonds.readFrom(teil)!!
        assertEquals("2026-09-30", s.datum)
        assertNull(s.vorMrd)
    }

    @Test
    fun liquidityStateCarriesMoneyMarketFunds() {
        val m = Geldmarktfonds.readFrom(ofr)
        val s = UsLiquiditaetApi.Stand(mmf = m)
        assertEquals(m, s.mmf)
        assertFalse(UsLiquiditaetApi.Stand().hatDaten)
    }

    // ------------------------------------------------------------ Form ADV

    // Excerpt from ia120126.csv (SEC, 01.12.2026) shortened to the columns read; values unchanged
    private val advKopf = "CIK#,Organization CRD#,SEC#,Primary Business Name,Legal Name,Main Office City,Main Office State,Main Office Country,Latest ADV Filing Date,5A,5F(2)(c)," +
        ('a'..'n').joinToString(",") { "5D($it)(1)" }
    private val advCsv = advKopf + "\r\n" +
        "1350694,105129,801-35875,\"BRIDGEWATER ASSOCIATES, LP\",\"BRIDGEWATER ASSOCIATES, LP\",WESTPORT,CT,United States,11/20/2026,1135,\"       150,159,985,476.00\",0,0,,0,0,73,7,,,0,0,6,0,7\r\n" +
        "1336528,132982,801-63688,\"PERSHING SQUARE CAPITAL MANAGEMENT, L.P.\",\"PERSHING SQUARE CAPITAL MANAGEMENT, L.P.\",NEW YORK,NY,United States,06/03/2026,48,\"        25,061,606,673.00\",0,0,0,1,0,4,0,0,0,0,0,0,1,0\r\n" +
        "1423053,148826,801-70860,CITADEL ADVISORS LLC,CITADEL ADVISORS LLC,MIAMI,FL,United States,11/23/2026,3284,\"       570,621,709,022.00\",,,,,,37,,,,,,,,\r\n" +
        "999,1,801-1,\"Zeile mit \"\"Anfuehrungszeichen\"\"\nund Zeilenumbruch\",Anderer Name,ORT,XX,United States,01/01/2026,1,\"1.00\",,,,,,,,,,,,,,\r\n"

    @Test
    fun advRowByCikClientsAsSumOfClientTypes() {
        val ziele = listOf(AdvManager.Ziel("0001350694", listOf("Bridgewater (Ray Dalio)", "Bridgewater Associates")), AdvManager.Ziel("0001423053", listOf("Citadel Advisors LLC")))
        val m = AdvManager.readFrom(StringReader(advCsv), ziele)
        assertEquals(setOf("1350694", "1423053"), m.keys)
        val b = m.getValue("1350694")
        assertEquals("105129", b.crd)
        assertEquals("801-35875", b.sec)
        assertEquals("BRIDGEWATER ASSOCIATES, LP", b.name)
        assertEquals(150_159_985_476.0, b.raum, 0.0)
        // 73 + 7 + 6 + 7
        assertEquals(93, b.kunden)
        assertEquals(1135, b.mitarbeiter)
        assertEquals("WESTPORT, CT", b.ort)
        assertEquals("United States", b.land)
        assertEquals("2026-11-20", b.tag)
        assertEquals("cik", b.treffer)
        assertEquals(37, m.getValue("1423053").kunden)
    }

    @Test
    fun advRowByNameWhenCikIsWrong() {
        // 13F filer "Pershing Square" has a different CIK than the adviser
        val ziele = listOf(AdvManager.Ziel("2026053", listOf("Pershing Square", "Bill Ackman")))
        val e = AdvManager.readFrom(StringReader(advCsv), ziele).getValue("2026053")
        assertEquals("name", e.treffer)
        assertEquals("132982", e.crd)
        assertEquals(25_061_606_673.0, e.raum, 0.0)
        assertEquals(6, e.kunden)
        // without a matching name no entry (Berkshire is not an adviser)
        assertTrue(AdvManager.readFrom(StringReader(advCsv), listOf(AdvManager.Ziel("1067983", listOf("Berkshire Hathaway Inc", "Warren Buffett")))).isEmpty())
    }

    @Test
    fun advCsvWithQuotesAndLineBreak() {
        val r = StringReader(advCsv)
        assertNotNull(AdvManager.sentenceOrRate(r))
        val s = AdvManager.sentenceOrRate(r)!!
        assertEquals("1350694", s[0])
        assertEquals("BRIDGEWATER ASSOCIATES, LP", s[3])
        AdvManager.sentenceOrRate(r); AdvManager.sentenceOrRate(r)
        val letzte = AdvManager.sentenceOrRate(r)!!
        assertEquals("Zeile mit \"Anfuehrungszeichen\"\nund Zeilenumbruch", letzte[3])
        assertEquals("ORT", letzte[5])
        assertNull(AdvManager.sentenceOrRate(r))
    }

    @Test
    fun advFileUrlAndIapdLink() {
        // real links of the page (07.12.2026); the file of the exempt advisers does not count
        val html = """<a href="/files/investment/data/other/information-about-registered-investment-advisers-exempt-reporting-advisers/ia120126-exempt.zip">x</a>
            <a href="/files/investment/data/other/information-about-registered-investment-advisers-exempt-reporting-advisers/ia120126.zip">y</a>
            <a href="/files/investment/data/other/information-about-registered-investment-advisers-exempt-reporting-advisers/ia110226-registered.zip">z</a>"""
        assertEquals(
            "https://www.sec.gov/files/investment/data/other/information-about-registered-investment-advisers-exempt-reporting-advisers/ia120126.zip",
            AdvManager.fileUrlFromPage(html),
        )
        assertNull(AdvManager.fileUrlFromPage("<a href=\"/x.zip\">"))
        assertEquals("https://adviserinfo.sec.gov/firm/summary/105129", AdvManager.iapdUrl("105129"))
    }
}
