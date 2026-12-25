package com.example.ads

import com.example.domain.planStatus
import com.example.ui.viewmodel.CompanyWorkspaceData

/**
 * True only when a company is loaded, its staff list has loaded, and its plan
 * is free. Paid plans and unknown/loading states return false, so no ads.
 */
fun CompanyWorkspaceData.isFreePlanForAds(): Boolean {
  val company = selectedCompany ?: return false
  if (!employeesLoaded) return false
  return !planStatus(company, employees).isPaid
}
